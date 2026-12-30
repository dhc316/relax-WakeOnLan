package com.quickwake.app.core

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AppViewModel internal constructor(
    application: Application,
    private val storage: LocalStorage,
    private val wol: WolSender,
    private val api: ServerApiClient,
    private val enableAutoProbe: Boolean = false
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application, LocalStorage(application), WolSender(), ServerApiClient(), enableAutoProbe = true
    )

    private val state = MutableStateFlow(storage.load())
    val uiState: StateFlow<AppUiState> = state.asStateFlow()
    private val current get() = state.value
    private var refreshJob: Job? = null
    private var resetJob: Job? = null
    private var probeJob: Job? = null
    private var scheduleRevision = 0L
    private var draftServer = current.activeServer.takeIf { current.mode == WakeMode.SERVER }
    private val creating = mutableSetOf<Triple<String, String, String>>()

    init {
        if (current.mode == WakeMode.SERVER && current.activeServer != null) refreshServerData()
    }

    // All mutations, including network continuations, run on the ViewModel's main dispatcher.
    private fun persist(next: AppUiState, clearHistory: Boolean = false) {
        val previous = current
        state.value = storage.update { latest ->
            // Headless wakes may have finished while this ViewModel remained alive.
            if (latest.history == previous.history) return@update next
            val saved = latest.savedDevices.associateBy { it.id }
            next.copy(
                history = if (clearHistory) emptyList() else
                    (latest.history + next.history).distinctBy { it.id }.sortedByDescending { it.timestampMs }.take(HISTORY_LIMIT),
                savedDevices = next.savedDevices.map { device ->
                    val last = saved[device.id]?.takeIf { it.mac == device.mac }?.lastWokenAt
                    if (last != null && last > (device.lastWokenAt ?: 0)) device.copy(lastWokenAt = last) else device
                }
            )
        }
        if (previous.pinnedWidgetDeviceId != next.pinnedWidgetDeviceId ||
            storage.resolveQuickTarget(previous) != storage.resolveQuickTarget(current)) {
            runCatching { QuickWakeWidgetProvider.refreshAll(getApplication()) }
        }
    }

    private fun toast(message: String?) {
        state.value = current.copy(toastMessage = message)
    }

    fun clearToast() = toast(null)

    fun setMode(mode: WakeMode) {
        switchMode(mode)
        if (mode == WakeMode.SERVER) refreshServerData()
    }

    private fun switchMode(mode: WakeMode) {
        if (mode != current.mode) {
            val blank = current.draftMac.isBlank() && current.draftName.isBlank()
            val next = current.copy(mode = mode, selectedDeviceId = null)
            if (mode == WakeMode.SERVER) draftServer = next.activeServer
            persist(if (blank) next.blankDraft() else next)
        }
    }

    fun updateDraftName(value: String) { state.value = current.copy(draftName = value) }
    fun updateDraftMac(value: String) { state.value = current.copy(draftMac = MacUtils.formatInput(value)) }
    fun updateDraftIp(value: String) { state.value = current.copy(draftIp = value.trim()) }
    fun updateDraftPort(value: String) { state.value = current.copy(draftPort = value.trim()) }
    fun updateDraftProbePort(value: String) {
        state.value = current.copy(draftProbePort = value.filter { it in '0'..'9' })
    }

    private fun AppUiState.blankDraft(): AppUiState {
        draftServer = activeServer.takeIf { mode == WakeMode.SERVER }
        val defaults = if (mode == WakeMode.DIRECT) directSettings else DirectWolSettings()
        return copy(selectedDeviceId = null, draftName = "", draftMac = "", draftProbePort = "",
            draftIp = defaults.defaultBroadcast, draftPort = defaults.defaultPort.toString())
    }

    fun createNewBlankDraft() { state.value = current.blankDraft() }

    fun selectSavedDevice(device: SavedDevice) {
        val next = current.copy(
            mode = if (device.source == "server") WakeMode.SERVER else WakeMode.DIRECT,
            selectedDeviceId = device.id, draftName = device.name, draftMac = device.mac,
            draftIp = device.ip, draftPort = device.port.toString(),
            draftProbePort = device.probePort?.toString().orEmpty()
        )
        draftServer = next.activeServer.takeIf { next.mode == WakeMode.SERVER }
        if (next.mode != current.mode) persist(next) else state.value = next
    }

    fun selectOnlineDevice(device: OnlineLanDevice) {
        draftServer = current.activeServer
        val saved = current.serverDevices.find { it.id == device.savedDeviceId }
        persist(current.copy(
            mode = WakeMode.SERVER, selectedDeviceId = device.savedDeviceId,
            draftName = saved?.name ?: device.hostname.ifBlank { device.ip },
            draftMac = device.mac, draftIp = device.ip, draftPort = saved?.port?.toString() ?: "9",
            draftProbePort = saved?.probePort?.toString().orEmpty()
        ))
    }

    private fun validate(mac: String, ip: String, port: Int): String? = when {
        !MacUtils.isValid(mac) -> "请输入有效的 MAC 地址"
        ip.isNotEmpty() && !MacUtils.isValidIpv4(ip) -> "请输入有效的 IPv4 地址"
        port !in 1..65535 -> "端口必须在 1–65535 之间"
        else -> null
    }

    fun saveCurrentDraft() {
        val draft = current
        val port = draft.draftPort.toIntOrNull() ?: 0
        validate(draft.draftMac, draft.draftIp, port)?.let { return toast(it) }
        val probePort = draft.draftProbePort.toIntOrNull()?.takeIf { it in 1..65535 }
        if (draft.draftProbePort.isNotEmpty() && probePort == null) return toast("探测端口必须在 1–65535 之间")
        val mac = MacUtils.normalize(draft.draftMac) ?: return
        val remote = draft.mode == WakeMode.SERVER
        val devices = if (remote) draft.serverDevices else draft.savedDevices
        val existing = devices.find { it.id == draft.selectedDeviceId }
            ?: devices.find { it.mac == mac }
        val name = draft.draftName.trim().ifEmpty { mac }
        val ip = if (remote) draft.draftIp else draft.draftIp.ifBlank { draft.directSettings.defaultBroadcast }
        val device = existing?.copy(name = name, mac = mac, ip = ip, port = port, probePort = probePort)
            ?: SavedDevice(if (remote) "" else newId(), name, mac, ip, port, probePort = probePort)
        if (!remote) {
            draftServer = null
            persist(draft.copy(savedDevices = devices.upsert(device), selectedDeviceId = device.id,
                draftName = name, draftIp = ip, toastMessage = "设备已保存"))
            return
        }
        val server = draft.activeServer ?: return toast("请先配置服务端")
        val key = Triple(server.id, server.baseUrl, mac)
        if (device.id.isEmpty() && !creating.add(key)) return
        editRemote(server, {
            try { api.saveDevice(server, device) }
            finally { if (device.id.isEmpty()) creating.remove(key) }
        }) { saved ->
            val unchanged = current.mode == draft.mode && current.selectedDeviceId == draft.selectedDeviceId &&
                current.draftMac == draft.draftMac && current.draftName == draft.draftName &&
                current.draftIp == draft.draftIp && current.draftPort == draft.draftPort &&
                current.draftProbePort == draft.draftProbePort
            persist(current.copy(serverDevices = current.serverDevices.upsert(saved), toastMessage = "设备已保存"))
            if (unchanged) selectSavedDevice(saved)
        }
    }

    private fun List<SavedDevice>.upsert(device: SavedDevice) =
        if (any { it.id == device.id }) map { if (it.id == device.id) device else it } else listOf(device) + this

    fun renameSavedDevice(deviceId: String, newName: String) {
        val name = newName.trim()
        if (name.isEmpty()) return toast("设备名称不能为空")
        fun renamed(device: SavedDevice): AppUiState = current.copy(
            draftName = if (current.selectedDeviceId == deviceId) device.name else current.draftName,
            toastMessage = "设备已重命名"
        )
        val local = current.savedDevices.find { it.id == deviceId }
        if (local != null) {
            val device = local.copy(name = name)
            persist(renamed(device).copy(savedDevices = current.savedDevices.upsert(device)))
            return
        }
        val server = current.activeServer ?: return
        val device = current.serverDevices.find { it.id == deviceId } ?: return
        editRemote(server, { api.saveDevice(server, device.copy(name = name)) }) {
            persist(renamed(it).copy(serverDevices = current.serverDevices.upsert(it)))
        }
    }

    fun deleteSavedDevice(deviceId: String) {
        fun deleted(): AppUiState {
            val next = if (current.selectedDeviceId == deviceId) current.blankDraft() else current
            return next.copy(toastMessage = "设备已删除",
                pinnedWidgetDeviceId = next.pinnedWidgetDeviceId?.takeUnless { it == deviceId })
        }
        if (current.savedDevices.any { it.id == deviceId }) {
            persist(deleted().copy(savedDevices = current.savedDevices.filterNot { it.id == deviceId }))
            return
        }
        val server = current.activeServer ?: return
        if (current.serverDevices.none { it.id == deviceId }) return
        editRemote(server, { api.deleteDevice(server, deviceId) }) {
            persist(deleted().copy(serverDevices = current.serverDevices.filterNot { it.id == deviceId }))
        }
    }

    private fun <T> editRemote(server: ServerProfile, operation: suspend () -> Result<T>, apply: (T) -> Unit) {
        viewModelScope.launch {
            val result = operation()
            if (!isCurrent(server)) return@launch
            result.onSuccess {
                apply(it)
                refreshAfterDeviceChange()
            }.onFailure { toast(it.message ?: "设备操作失败") }
        }
    }

    fun wakeCurrentTarget() {
        val draft = current
        wakeSpecific(draft.draftName, draft.draftMac, draft.draftIp, draft.draftPort.toIntOrNull() ?: 0,
            draft.selectedDeviceId)
    }

    fun wakeSpecific(name: String, mac: String, ip: String, port: Int, deviceId: String? = null) {
        wake(name, mac, ip, port, deviceId, current.mode, current.activeServer)
    }

    fun wakeOnlineDevice(device: OnlineLanDevice) {
        val server = current.activeServer ?: return toast("请先配置服务端")
        val saved = current.serverDevices.find {
            it.id == device.savedDeviceId && MacUtils.normalize(it.mac) == MacUtils.normalize(device.mac)
        }
        wake(saved?.name ?: device.hostname.ifBlank { device.ip }, device.mac, device.ip,
            saved?.port ?: 9, saved?.id, WakeMode.SERVER, server)
    }

    fun replayHistory(item: WakeHistoryItem) {
        val server = if (item.mode == WakeMode.SERVER) {
            current.servers.singleOrNull {
                if (item.serverId != null) it.id == item.serverId else it.name == item.serverName
            } ?: return toast("原服务端已删除或无法唯一匹配，无法重放")
        } else null
        wake(item.deviceName, item.mac, item.ip, item.port, null, item.mode, server)
    }

    private fun wake(name: String, mac: String, ip: String, port: Int, deviceId: String?,
                     route: WakeMode, profile: ServerProfile?) {
        val start = current
        if (start.wakeState == WakeVisualState.SENDING && !start.isWaitingOnline) return
        resetJob?.cancel()
        probeJob?.cancel()
        val target = ip.trim()
        validate(mac, target, port)?.let { return finishWake(false, it) }
        val normalized = MacUtils.normalize(mac) ?: return
        val label = name.trim().ifEmpty { normalized }
        val server = if (route == WakeMode.SERVER) {
            profile ?: return finishWake(false, "请先配置服务端")
        } else null
        val settings = start.directSettings
        val address = if (server == null) target.ifBlank { settings.defaultBroadcast } else target
        state.value = start.copy(
            wakeState = WakeVisualState.SENDING,
            isWaitingOnline = false,
            hostConfirmedOnline = false,
            wakeStatusText = "正在发送唤醒信号"
        )
        viewModelScope.launch {
            val outcome = if (server == null) {
                wol.sendPackets(normalized, address, port, settings.repeatCount).map {
                    "已发送 ${it.size} 个魔术包"
                }
            } else {
                val remoteId = start.serverDevices.find { it.id == deviceId && MacUtils.normalize(it.mac) == normalized }?.id
                api.wakeRemote(server, normalized, address, port, remoteId, label)
            }
            val message = outcome.getOrElse { it.message ?: "发送失败" }
            val entry = WakeHistoryItem(newId(), label, normalized, address, port, route,
                server?.name, outcome.isSuccess, message, System.currentTimeMillis(), server?.id)
            val devices = current.savedDevices.map {
                if (route == WakeMode.DIRECT && outcome.isSuccess && it.mac == normalized) it.copy(lastWokenAt = entry.timestampMs) else it
            }
            persist(current.copy(savedDevices = devices, history = (listOf(entry) + current.history).take(HISTORY_LIMIT)))
            if (enableAutoProbe && outcome.isSuccess && MacUtils.isUnicastProbeIp(address)) {
                startPostWakeProbe(route, server, address, deviceId, message)
            } else {
                finishWake(outcome.isSuccess, message)
            }
            if (server != null && isCurrent(server)) {
                connection(server, outcome.exceptionOrNull())
                if (outcome.isSuccess) refreshAfterDeviceChange()
            }
        }
    }

    private fun startPostWakeProbe(
        route: WakeMode,
        server: ServerProfile?,
        ip: String,
        deviceId: String?,
        initialMessage: String
    ) {
        probeJob?.cancel()
        state.value = current.copy(
            wakeState = WakeVisualState.SUCCESS,
            isWaitingOnline = true,
            hostConfirmedOnline = false,
            wakeStatusText = initialMessage
        )
        probeJob = viewModelScope.launch {
            repeat(15) { attempt ->
                delay(3000)
                if (attempt == 0) {
                    state.value = current.copy(wakeStatusText = "魔术包已发送，正在等待主机上线...")
                }
                val online = if (route == WakeMode.SERVER && server != null) {
                    api.probeHost(server, ip).getOrDefault(false)
                } else {
                    val port = current.savedDevices.find { it.id == deviceId && it.ip == ip }?.probePort
                    probeDirect(ip, port, 900)
                }
                if (online) {
                    val updated = if (deviceId != null) {
                        current.deviceStatuses + (deviceId to true)
                    } else current.deviceStatuses
                    state.value = current.copy(deviceStatuses = updated)
                    finishWake(true, "主机已上线", confirmedOnline = true)
                    return@launch
                }
            }
            finishWake(true, "魔术包已发送（主机暂未响应探测）")
        }
    }

    private fun finishWake(success: Boolean, message: String, confirmedOnline: Boolean = false) {
        probeJob?.cancel()
        state.value = current.copy(
            wakeState = if (success) WakeVisualState.SUCCESS else WakeVisualState.ERROR,
            isWaitingOnline = false,
            hostConfirmedOnline = confirmedOnline,
            wakeStatusText = message
        )
        resetJob = viewModelScope.launch {
            delay(2800)
            state.value = current.copy(
                wakeState = WakeVisualState.IDLE,
                isWaitingOnline = false,
                hostConfirmedOnline = false,
                wakeStatusText = "点击一键唤醒"
            )
        }
    }

    // HostProber owns the private default list. Only try the extra port here.
    private suspend fun probeDirect(ip: String, port: Int?, timeoutMs: Int): Boolean {
        if (port != null && MacUtils.isUnicastProbeIp(ip)) {
            val responded = withContext(Dispatchers.IO) {
                try {
                    Socket().use { it.connect(InetSocketAddress(ip.trim(), port), timeoutMs) }
                    true
                } catch (_: ConnectException) {
                    true // A TCP refusal also confirms the host is up.
                } catch (_: IOException) {
                    false
                }
            }
            if (responded) return true
        }
        return HostProber.probe(ip, timeoutMs)
    }

    fun refreshDeviceStatuses() {
        val server = current.activeServer
        if (current.mode == WakeMode.SERVER && server != null) {
            viewModelScope.launch {
                val res = api.fetchDeviceStatuses(server).getOrNull() ?: return@launch
                if (isCurrent(server)) {
                    state.value = current.copy(deviceStatuses = current.deviceStatuses + res)
                }
            }
        } else {
            val locals = current.savedDevices
            viewModelScope.launch {
                val map = mutableMapOf<String, Boolean>()
                for (dev in locals) {
                    if (MacUtils.isUnicastProbeIp(dev.ip)) {
                        map[dev.id] = probeDirect(dev.ip, dev.probePort, timeoutMs = 600)
                    }
                }
                state.value = current.copy(deviceStatuses = current.deviceStatuses + map)
            }
        }
    }

    fun clearHistory() = persist(current.copy(history = emptyList()), clearHistory = true)

    fun pinDeviceForQuickAction(deviceId: String?) {
        val pinned = deviceId?.takeUnless { it == current.pinnedWidgetDeviceId }
        persist(current.copy(pinnedWidgetDeviceId = pinned,
            toastMessage = if (pinned == null) "已取消固定" else "已固定快捷唤醒设备"))
    }

    fun importPairingPayload(raw: String): Boolean {
        val payload = PairingParser.parse(raw) ?: return invalid("配对信息无效")
        if (!upsertServer(null, payload.name, payload.baseUrl, payload.apiKey)) return false
        switchMode(WakeMode.SERVER)
        toast("已导入服务端：${payload.name}")
        return true
    }

    private fun invalid(message: String?): Boolean {
        toast(message)
        return false
    }

    fun upsertServer(id: String?, name: String, baseUrl: String, apiKey: String): Boolean {
        val url = try { normalizeBaseUrl(baseUrl) } catch (e: IllegalArgumentException) { return invalid(e.message) }
        if (apiKey.isBlank() || apiKey.trim().any { it !in '!'..'~' }) return invalid("请检查 API Key")
        val profile = ServerProfile(id ?: newId(), name.trim().ifEmpty { "我的服务端" }, url, apiKey.trim())
        val profiles = current.servers.filterNot { it.id == profile.id } + profile
        activate(profiles, profile.id)
        return true
    }

    fun deleteServer(id: String) {
        val profiles = current.servers.filterNot { it.id == id }
        if (current.activeServer?.id == id) activate(profiles, profiles.firstOrNull()?.id)
        else persist(current.copy(servers = profiles))
    }

    fun selectServer(id: String) {
        if (current.servers.any { it.id == id }) activate(current.servers, id)
    }

    private fun activate(servers: List<ServerProfile>, id: String?) {
        refreshJob?.cancel()
        val previous = current
        val sameServer = previous.activeServer?.let { old ->
            servers.any { it.id == id && it.id == old.id && it.baseUrl == old.baseUrl && it.apiKey == old.apiKey }
        } == true
        val next = previous.copy(
            servers = servers, activeServerId = id, onlineLanDevices = emptyList(), lanWarning = null,
            serverDevices = if (sameServer) previous.serverDevices else emptyList(),
            schedules = if (sameServer) previous.schedules else emptyList(),
            pinnedWidgetDeviceId = previous.pinnedWidgetDeviceId?.takeUnless { pin ->
                !sameServer && previous.serverDevices.any { it.id == pin }
            },
            serverConnected = false, serverStatusText = "未连接服务端", isScanningLan = false, isRefreshingServer = false
        )
        val stale = draftServer?.let { it.id != id || it.baseUrl != next.activeServer?.baseUrl } == true
        if (next.mode == WakeMode.SERVER) draftServer = next.activeServer
        persist(if (stale) next.blankDraft() else next)
        if (id != null) refreshAfterDeviceChange()
    }

    fun testServer(baseUrl: String, apiKey: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            api.testConnection(baseUrl, apiKey).fold(
                onSuccess = { onResult(true, "连接成功：$it") },
                onFailure = { onResult(false, it.message ?: "连接失败") }
            )
        }
    }

    // A late completion from a removed or edited profile must not populate another server's lists.
    private fun isCurrent(server: ServerProfile): Boolean = current.activeServer?.let {
        it.id == server.id && it.baseUrl == server.baseUrl && it.apiKey == server.apiKey
    } == true

    private fun connection(server: ServerProfile, failure: Throwable?) {
        val connected = failure == null
        val next = current.copy(
            serverConnected = connected,
            serverStatusText = if (connected) "已连接 ${server.name}" else failure?.message ?: "连接失败",
            servers = current.servers.map { if (it.id == server.id) it.copy(lastConnectedOk = connected) else it }
        )
        if (next.servers != current.servers) persist(next) else state.value = next
    }

    fun createSchedule(name: String, mac: String, ip: String, port: Int, cron: String, deviceId: String? = null) {
        validate(mac, ip.trim(), port)?.let { return toast(it) }
        if (name.isBlank() || cron.isBlank()) return toast("请填写计划名称和 Cron 表达式")
        val normalized = MacUtils.normalize(mac) ?: return
        editSchedule("计划已创建") { server ->
            api.createSchedule(server, name.trim(), normalized, ip.trim(), port, cron.trim(), deviceId)
        }
    }

    fun toggleSchedule(scheduleId: String, enabled: Boolean) {
        editSchedule(if (enabled) "计划已启用" else "计划已停用") { server ->
            api.updateSchedule(server, scheduleId, JSONObject().put("enabled", enabled))
        }
    }

    fun deleteSchedule(scheduleId: String) {
        editSchedule("计划已删除", deleteId = scheduleId) { server ->
            api.deleteSchedule(server, scheduleId).map { null }
        }
    }

    fun runSchedule(scheduleId: String) {
        editSchedule("计划已执行") { server -> api.runSchedule(server, scheduleId) }
    }

    private fun editSchedule(
        message: String, deleteId: String? = null,
        operation: suspend (ServerProfile) -> Result<WakeSchedule?>
    ) {
        val server = current.activeServer ?: return toast("请先配置服务端")
        viewModelScope.launch {
            val result = operation(server)
            if (!isCurrent(server)) return@launch
            result.onSuccess { saved ->
                scheduleRevision++
                val schedules = current.schedules
                val updated = when {
                    saved == null -> schedules.filterNot { it.id == deleteId }
                    schedules.any { it.id == saved.id } -> schedules.map { if (it.id == saved.id) saved else it }
                    else -> listOf(saved) + schedules
                }
                state.value = current.copy(schedules = updated, toastMessage = message)
            }.onFailure { toast(it.message ?: "计划操作失败") }
        }
    }

    private fun refreshAfterDeviceChange() {
        // With automatic background checks disabled, keep implicit refreshes device-only.
        refreshServerData(scanLan = false, includeSchedules = enableAutoProbe)
    }

    fun refreshServerData(scanLan: Boolean = false) = refreshServerData(scanLan, includeSchedules = true)

    private fun refreshServerData(scanLan: Boolean, includeSchedules: Boolean) {
        val server = current.activeServer ?: return toast("请先配置服务端")
        refreshJob?.cancel()
        state.value = current.copy(isRefreshingServer = true, isScanningLan = scanLan)
        refreshJob = viewModelScope.launch {
            val devices = api.fetchDevices(server)
            if (!isCurrent(server)) return@launch
            val lan = if (devices.isSuccess) api.fetchLan(server, scan = scanLan) else null
            if (!isCurrent(server)) return@launch
            val failure = devices.exceptionOrNull() ?: lan?.exceptionOrNull()
            val next = current.copy(
                isScanningLan = false,
                serverDevices = devices.getOrNull() ?: current.serverDevices,
                onlineLanDevices = lan?.getOrNull()?.devices ?: current.onlineLanDevices,
                lanWarning = lan?.getOrNull()?.warning,
                toastMessage = failure?.message ?: current.toastMessage
            )
            if (next.serverDevices != current.serverDevices) persist(next) else state.value = next
            connection(server, failure)
            if (includeSchedules && devices.isSuccess) {
                val revision = scheduleRevision
                val schedules = api.fetchSchedules(server)
                if (!isCurrent(server)) return@launch
                if (revision == scheduleRevision) {
                    schedules.onSuccess { state.value = current.copy(schedules = it) }
                        .onFailure {
                            if (it is ServerApiException && it.status == 404) {
                                state.value = current.copy(schedules = emptyList())
                            } else toast(it.message ?: "加载计划失败")
                        }
                }
            }
            state.value = current.copy(isRefreshingServer = false)
            if (enableAutoProbe && failure == null) refreshDeviceStatuses()
        }
    }

    fun updateDirectSettings(broadcast: String, port: Int, repeat: Int): Boolean {
        if (!MacUtils.isValidIpv4(broadcast)) return invalid("请输入有效的 IPv4 地址")
        if (port !in 1..65535 || repeat !in 1..10) return invalid("端口或连发包数超出范围")
        val defaults = DirectWolSettings(broadcast.trim(), port, repeat)
        val previous = current.directSettings
        val useDefaults = current.mode == WakeMode.DIRECT && current.selectedDeviceId == null
        persist(current.copy(
            directSettings = defaults,
            draftIp = if (useDefaults && current.draftIp == previous.defaultBroadcast) defaults.defaultBroadcast else current.draftIp,
            draftPort = if (useDefaults && current.draftPort == previous.defaultPort.toString()) port.toString() else current.draftPort,
            toastMessage = "参数已保存"
        ))
        return true
    }

    private fun newId() = UUID.randomUUID().toString()
}
