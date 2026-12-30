package com.quickwake.app.core

import android.app.Application
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class V120CoreTest {
    @Test
    fun widgetAndTileUseSavedLanguageOrSystemLocale() {
        val en = QuickWakeText("en", Locale.CHINA)
        val zh = QuickWakeText("zh", Locale.US)
        assertEquals("Waking...", en.waking)
        assertEquals("正在唤醒...", zh.waking)
        assertEquals("Save a device first", en.subtitle(null))
        assertEquals("请先保存设备", zh.subtitle(null))
        assertEquals("Wake failed", en.failure(IOException()))
        assertEquals("唤醒失败", zh.failure(IOException()))
        assertEquals("Sent 1 packet(s)", en.success("已发送 1 个魔术包"))
        val remoteMessage = "已通过服务端发送 12 个魔术包"
        assertEquals("NAS: Sent 12 packet(s)", en.success(remoteMessage, "NAS"))
        assertEquals("NAS：$remoteMessage", zh.success(remoteMessage, "NAS"))
        assertEquals("点击唤醒", QuickWakeText("auto", Locale.TAIWAN).tapToWake)
        assertEquals("Tap to wake", QuickWakeText("auto", Locale.FRANCE).tapToWake)
        assertEquals("Not configured", QuickWakeText(null, Locale.US).notConfigured)
    }

    private var raw: String? = null
    private val storage = LocalStorage({ raw }, { raw = it })
    private val mac = "AA:BB:CC:DD:EE:FF"
    private val local = SavedDevice("d", "PC", mac, port = 7, probePort = 65535)
    private val remote = local.copy(id = "r", name = "NAS", source = "server", favorite = true, probePort = 22)
    private val server = ServerProfile("s", "Home", "https://home.example", "qw_key")
    private val api = ServerApiClient()
    private val schedule = """{"id":"job-1","name":"Start","mac":"$mac","device_id":"r","ip":"",
        "port":7,"cron":"30 8 * * 1-5","enabled":true,"next_run_at":"2026-12-31T08:30:00Z",
        "last_run_at":null,"last_status":null,"last_message":null}"""

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun teardown() = Dispatchers.resetMain()

    private fun model() = AppViewModel(Application(), storage, WolSender { error("Unexpected send") }, api)

    private fun MockWebServer.reply(body: String, code: Int = 200) {
        enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun MockWebServer.sent(method: String, path: String): JSONObject {
        val request = checkNotNull(takeRequest(2, TimeUnit.SECONDS))
        assertEquals(method, request.method)
        assertEquals("/api/$path", request.path)
        assertEquals(server.apiKey, request.getHeader("X-API-Key"))
        return JSONObject(request.body.readUtf8().ifEmpty { "{}" })
    }

    @Test fun pairingUriRoundTripsEncodedSeparatorsAndUnicode() {
        val key = "qw_!+=&%?#~"
        val uri = PairingParser.buildUri("HTTPS://Home.Example:8080/relay///", key, "书房 + PC")
        assertTrue(uri.startsWith("relaxwol://pair?url=https%3A%2F%2Fhome.example%3A8080%2Frelay&key="))
        assertEquals(PairingPayload("https://home.example:8080/relay", key, "书房 + PC"), PairingParser.parse(uri))
        assertEquals(PairingPayload("http://home:8000", "a+b", "home"),
            PairingParser.parse("relaxwol://pair?key=a%2Bb&url=http%3A%2F%2Fhome%3A8000&name="))
    }

    @Test fun jsonAcceptsBothKeyNamesAndDefaultsNameToHost() {
        assertEquals(PairingPayload("http://home", "abc", "Home"),
            PairingParser.parse("""{"url":"http://home/","api_key":"abc","name":"Home"}"""))
        assertEquals(PairingPayload("https://home:4433", "abc", "home"),
            PairingParser.parse("""{"url":"https://home:4433","key":"abc"}"""))
    }

    @Test fun malformedPairingIsRejected() {
        listOf("", "{", "{}", "https://pair?url=http://home&key=k",
            "relaxwol://other?url=http://home&key=k", "relaxwol://pair?url=http://home",
            "relaxwol://pair?url=http://home&key=bad%ZZ", "relaxwol://pair?url=http://home&key=x&key=y",
            "relaxwol://pair?url=http://home&key=x#ignored", "relaxwol://pair?url=http://home&key=%0A",
            """{"url":"http://home","key":123}""", """{"url":"http://home","key":"abc"}junk"""
        ).forEach { assertNull(it, PairingParser.parse(it)) }
        listOf("ftp://home", "http:home", "http://", "https://user:pass@home",
            "https://home?q=1", "https://home/#fragment").forEach {
            assertNull(it, PairingParser.parse("""{"url":"$it","key":"abc"}"""))
        }
        listOf("", " ", "bad key", "中文", "key\n", "key\u007f").forEach {
            assertNull(PairingParser.parse(JSONObject().put("url", server.baseUrl).put("key", it).toString()))
        }
    }

    @Test fun snapshotPersistsProbePortPinAndServerCacheOnly() {
        val state = AppUiState(savedDevices = listOf(local), serverDevices = listOf(remote),
            servers = listOf(server), activeServerId = "s", pinnedWidgetDeviceId = "r")
        storage.save(state.copy(draftProbePort = "80", onlineLanDevices = listOf(OnlineLanDevice("10.0.0.1", mac, ""))))
        assertEquals(state, storage.load())
        assertEquals(QuickWakeTarget(remote, WakeMode.SERVER, server), storage.resolveQuickTarget())
        val json = JSONObject(raw!!)
        json.remove("pinnedWidgetDeviceId")
        json.remove("cachedServerDevices")
        json.getJSONArray("savedDevices").getJSONObject(0).remove("probe_port")
        raw = json.toString()
        assertNull(storage.load().savedDevices.single().probePort)
        assertTrue(storage.load().serverDevices.isEmpty())
        assertNull(storage.load().pinnedWidgetDeviceId)
    }

    @Test fun targetResolutionUsesPinThenFavoriteThenAvailableRoute() {
        val state = AppUiState(savedDevices = listOf(local), serverDevices = listOf(remote), servers = listOf(server))
        val direct = QuickWakeTarget(local, WakeMode.DIRECT, null)
        assertNull(storage.resolveQuickTarget(AppUiState()))
        assertEquals(direct, storage.resolveQuickTarget(state.copy(pinnedWidgetDeviceId = "d")))
        assertEquals(remote, storage.resolveQuickTarget(state.copy(pinnedWidgetDeviceId = "missing"))?.device)
        assertEquals(direct, storage.resolveQuickTarget(state.copy(serverDevices = listOf(remote.copy(favorite = false)))))
        val offline = state.copy(servers = emptyList(), pinnedWidgetDeviceId = "r")
        assertEquals(direct, storage.resolveQuickTarget(offline))
        assertEquals(QuickWakeTarget(remote, WakeMode.SERVER, null),
            storage.resolveQuickTarget(offline.copy(savedDevices = emptyList())))
    }

    @Test fun quickWakeUsesRepeatCountAndPreservesHeadlessHistoryAcrossAppWrites() = runBlocking {
        storage.save(AppUiState(savedDevices = listOf(local), directSettings = DirectWolSettings(repeatCount = 2)))
        val vm = model()
        val ports = mutableListOf<Int>()
        val executor = WakeExecutor(storage, WolSender { ports.add(it.port) })
        assertEquals("PC" to "已发送 2 个魔术包", executor.wakeQuickTarget().getOrThrow())
        assertEquals(listOf(7, 7), ports)
        vm.pinDeviceForQuickAction("d")
        val saved = storage.load()
        assertEquals(saved.history.single().timestampMs, saved.savedDevices.single().lastWokenAt)
        assertTrue(saved.history.single().success)
        assertTrue(WakeExecutor(storage, WolSender { throw IOException("offline") }).wakeQuickTarget().isFailure)
        assertFalse(storage.load().history.first().success)
        assertEquals("offline", storage.load().history.first().message)
        vm.clearHistory()
        assertTrue(storage.load().history.isEmpty())
    }

    @Test fun serverQuickWakeUsesCachedDeviceAndNeverBroadcastsWithoutProfile() = runBlocking {
        MockWebServer().use { http ->
            http.start()
            val profile = server.copy(baseUrl = http.url("/").toString())
            storage.save(AppUiState(serverDevices = listOf(remote), servers = listOf(profile)))
            val executor = WakeExecutor(storage, WolSender { error("unexpected direct send") })
            http.reply("""{"ok":true,"packets_sent":3}""")
            assertEquals("NAS", executor.wakeQuickTarget().getOrThrow().first)
            assertEquals("r", http.sent("POST", "wake").getString("device_id"))
            assertEquals("s", storage.load().history.single().serverId)
            storage.save(AppUiState(serverDevices = listOf(remote)))
            assertTrue(executor.wakeQuickTarget().isFailure)
            assertEquals(WakeMode.SERVER, storage.load().history.single().mode)
            assertFalse(storage.load().history.single().success)
            storage.save(AppUiState())
            assertTrue(executor.wakeQuickTarget().isFailure)
            assertTrue(storage.load().history.isEmpty())
        }
    }

    @Test fun probeAndLanFieldsRoundTripAndCanBeCleared() = runBlocking {
        MockWebServer().use { http ->
            http.start()
            val profile = server.copy(baseUrl = http.url("/").toString())
            val device = """{"id":"r","name":"NAS","mac":"$mac","probe_port":22}"""
            http.reply("""{"device":$device}""")
            assertEquals(22, api.saveDevice(profile, remote).getOrThrow().probePort)
            assertEquals(22, http.sent("PUT", "devices/r").getInt("probe_port"))
            http.reply("""{"device":${JSONObject(device).put("probe_port", JSONObject.NULL)}}""")
            assertNull(api.saveDevice(profile, remote.copy(probePort = null)).getOrThrow().probePort)
            val body = http.sent("PUT", "devices/r")
            assertTrue(body.has("probe_port") && body.isNull("probe_port"))
            http.reply("""{"devices":[$device,${JSONObject(device).put("probe_port", 65536)}]}""")
            assertEquals(listOf(22, null), api.fetchDevices(profile).getOrThrow().map { it.probePort })
            http.sent("GET", "devices")
            http.reply("""{"devices":[{"ip":"10.1.1.2","mac":"$mac","reachability":"confirmed","arp_state":"reachable"},
                {"ip":"10.1.1.3","mac":"$mac"}]}""")
            val lan = api.fetchLan(profile).getOrThrow().devices
            assertEquals(listOf("confirmed", "arp_cache"), lan.map { it.reachability })
            assertEquals(listOf("reachable", "arp_cache"), lan.map { it.arpState })
        }
    }

    @Test fun schedulesUseAuthenticatedCrudAndRunEndpoints() = runBlocking {
        MockWebServer().use { http ->
            http.start()
            val profile = server.copy(baseUrl = http.url("/").toString())
            http.reply("""{"schedules":[$schedule]}""")
            val job = api.fetchSchedules(profile).getOrThrow().single()
            http.sent("GET", "schedules")
            assertEquals(WakeSchedule("job-1", "Start", "r", mac, "", 7, "30 8 * * 1-5", true,
                nextRunAt = "2026-12-31T08:30:00Z"), job)
            http.reply("""{"schedule":$schedule}""", 201)
            assertEquals(job, api.createSchedule(profile, "Start", mac, "", 7, job.cron, "r").getOrThrow())
            val body = http.sent("POST", "schedules")
            assertEquals("r", body.getString("device_id"))
            assertEquals(job.cron, body.getString("cron"))
            assertTrue(body.getBoolean("enabled"))
            val disabled = JSONObject(schedule).put("enabled", false)
            http.reply("""{"schedule":$disabled}""")
            assertFalse(api.updateSchedule(profile, job.id, JSONObject().put("enabled", false)).getOrThrow().enabled)
            assertFalse(http.sent("PUT", "schedules/job-1").getBoolean("enabled"))
            val ran = disabled.put("last_run_at", "2026-12-30T08:30:00Z").put("last_status", "ok").put("last_message", "sent")
            http.reply("""{"ok":true,"schedule":$ran,"packets_sent":3}""")
            val result = api.runSchedule(profile, job.id).getOrThrow()
            http.sent("POST", "schedules/job-1/run")
            assertEquals("sent", result.lastMessage)
            assertEquals("ok", result.lastStatus)
            assertEquals("2026-12-30T08:30:00Z", result.lastRunAt)
            http.reply("""{"deleted":true,"id":"job-1"}""")
            api.deleteSchedule(profile, job.id).getOrThrow()
            http.sent("DELETE", "schedules/job-1")
            assertTrue(api.runSchedule(profile, "../wake").isFailure)
            assertEquals(5, http.requestCount)
        }
    }

    @Test fun draftProbePortValidationSelectionAndPinToggle() {
        val vm = model()
        vm.updateDraftMac(mac)
        for (invalid in listOf("0", "65536", "999999999999")) {
            vm.updateDraftProbePort(invalid)
            vm.saveCurrentDraft()
            assertTrue(storage.load().savedDevices.isEmpty())
        }
        vm.updateDraftProbePort(" 22/tcp ")
        vm.saveCurrentDraft()
        val saved = storage.load().savedDevices.single()
        assertEquals(22, saved.probePort)
        vm.createNewBlankDraft()
        assertEquals("", vm.uiState.value.draftProbePort)
        vm.selectSavedDevice(saved)
        assertEquals("22", vm.uiState.value.draftProbePort)
        vm.updateDraftProbePort("")
        vm.saveCurrentDraft()
        assertNull(storage.load().savedDevices.single().probePort)
        vm.pinDeviceForQuickAction(saved.id)
        assertEquals(saved.id, storage.load().pinnedWidgetDeviceId)
        vm.pinDeviceForQuickAction(saved.id)
        assertNull(storage.load().pinnedWidgetDeviceId)
        vm.pinDeviceForQuickAction(saved.id)
        vm.pinDeviceForQuickAction(null)
        assertNull(storage.load().pinnedWidgetDeviceId)
    }

    @Test fun directStatusCheckConnectsToConfiguredPortFirst() = runTest {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 2000
            val device = local.copy(ip = "127.0.0.1", probePort = listener.localPort)
            storage.save(AppUiState(savedDevices = listOf(device)))
            val vm = model()
            vm.refreshDeviceStatuses()
            val checked = vm.uiState.first { it.deviceStatuses.containsKey(device.id) }
            assertEquals(true, checked.deviceStatuses[device.id])
            listener.accept().use { assertTrue(it.inetAddress.isLoopbackAddress) }
        }
    }

    @Test fun pairingActivatesServerCachesDevicesAndToleratesLegacySchedule404() = runTest {
        MockWebServer().use { http ->
            http.start()
            val vm = model()
            assertFalse(vm.importPairingPayload("invalid"))
            assertNotNull(vm.uiState.value.toastMessage)
            assertTrue(storage.load().servers.isEmpty())
            fun lists() {
                http.reply("""{"devices":[{"id":"r","mac":"$mac","name":"NAS","probe_port":22}]}""")
                http.reply("""{"devices":[]}""")
            }
            lists()
            assertTrue(vm.importPairingPayload(PairingParser.buildUri(http.url("/").toString(), server.apiKey, "Home")))
            val paired = vm.uiState.first { !it.isRefreshingServer }
            assertEquals(WakeMode.SERVER, storage.load().mode)
            assertEquals("Home", paired.activeServer?.name)
            assertEquals(server.apiKey, storage.load().activeServer?.apiKey)
            assertEquals(22, storage.load().serverDevices.single().probePort)
            vm.pinDeviceForQuickAction("r")
            assertEquals(paired.activeServer, storage.resolveQuickTarget()?.server)
            lists()
            http.reply("""{"schedules":[$schedule]}""")
            vm.refreshServerData()
            assertEquals("job-1", vm.uiState.first { !it.isRefreshingServer }.schedules.single().id)
            vm.clearToast()
            lists()
            http.reply("Not found", 404)
            vm.refreshServerData()
            val legacy = vm.uiState.first { !it.isRefreshingServer }
            assertTrue(legacy.serverConnected)
            assertTrue(legacy.schedules.isEmpty())
            assertNull(legacy.toastMessage)
            vm.deleteServer(paired.activeServer!!.id)
            assertNull(storage.resolveQuickTarget())
        }
    }

    @Test fun automaticPairingRefreshLoadsSchedulesAndClearsThemWhenServerChanges() = runTest {
        MockWebServer().use { http ->
            http.start()
            val vm = AppViewModel(Application(), storage, WolSender { error("Unexpected send") }, api,
                enableAutoProbe = true)
            http.reply("""{"devices":[]}""")
            http.reply("""{"devices":[]}""")
            http.reply("""{"schedules":[$schedule]}""")
            http.reply("""{"statuses":{"r":{"checked":true,"online":true}}}""")
            assertTrue(vm.importPairingPayload(PairingParser.buildUri(http.url("/").toString(), server.apiKey, "Home")))
            val loaded = vm.uiState.first { it.deviceStatuses["r"] == true }
            assertEquals("job-1", loaded.schedules.single().id)
            http.sent("GET", "devices")
            http.sent("GET", "lan/devices?refresh=false")
            http.sent("GET", "schedules")
            http.sent("GET", "devices/status")
            vm.deleteServer(loaded.activeServer!!.id)
            assertTrue(vm.uiState.value.schedules.isEmpty())
        }
    }

    @Test fun viewModelAppliesScheduleResponses() = runTest {
        MockWebServer().use { http ->
            http.start()
            storage.save(AppUiState(servers = listOf(server.copy(baseUrl = http.url("/").toString()))))
            val vm = model()
            http.reply("""{"schedule":$schedule}""", 201)
            vm.createSchedule("Start", mac, "", 7, "30 8 * * 1-5", "r")
            val created = vm.uiState.first { it.schedules.isNotEmpty() }.schedules.single()
            assertTrue(created.enabled)
            val disabled = JSONObject(schedule).put("enabled", false)
            http.reply("""{"schedule":$disabled}""")
            vm.toggleSchedule(created.id, false)
            vm.uiState.first { !it.schedules.single().enabled }
            http.reply("""{"ok":true,"schedule":${disabled.put("last_status", "ok")}}""")
            vm.runSchedule(created.id)
            vm.uiState.first { it.schedules.single().lastStatus == "ok" }
            http.reply("""{"deleted":true}""")
            vm.deleteSchedule(created.id)
            vm.uiState.first { it.schedules.isEmpty() }
            assertEquals(4, http.requestCount)
        }
    }
}
