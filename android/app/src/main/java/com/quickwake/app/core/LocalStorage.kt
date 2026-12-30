package com.quickwake.app.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val HISTORY_LIMIT = 100

private val snapshotLock = Any()

class LocalStorage internal constructor(
    private val read: () -> String?,
    private val write: (String) -> Unit
) {
    constructor(context: Context) : this(context.getSharedPreferences("quickwake", Context.MODE_PRIVATE))

    private constructor(prefs: SharedPreferences) : this(
        { prefs.getString("state", null) },
        { value -> prefs.edit().putString("state", value).apply() }
    )

    private fun devices(items: List<SavedDevice>) = JSONArray(items.map {
        it.fields().put("id", it.id).put("lastWokenAt", it.lastWokenAt).put("source", it.source)
    })

    // The activity, widget and tile use separate LocalStorage instances in the same process.
    internal fun update(transform: (AppUiState) -> AppUiState): AppUiState = synchronized(snapshotLock) {
        transform(load()).also(::save)
    }

    // Cache only the active profile's saved devices, never LAN results or drafts.
    fun save(state: AppUiState) = synchronized(snapshotLock) {
        val settings = state.directSettings
        val json = JSONObject()
            .put("mode", state.mode.name)
            .put("activeServerId", state.activeServerId ?: JSONObject.NULL)
            .put("pinnedWidgetDeviceId", state.pinnedWidgetDeviceId ?: JSONObject.NULL)
            .put("directSettings", JSONObject()
                .put("defaultBroadcast", settings.defaultBroadcast)
                .put("defaultPort", settings.defaultPort)
                .put("repeatCount", settings.repeatCount))
            .put("savedDevices", devices(state.savedDevices))
            .put("cachedServerDevices", devices(state.serverDevices))
            .put("servers", JSONArray(state.servers.map {
                JSONObject().put("id", it.id).put("name", it.name).put("baseUrl", it.baseUrl)
                    .put("apiKey", it.apiKey).put("lastHostname", it.lastHostname)
                    .put("lastConnectedOk", it.lastConnectedOk)
            }))
            .put("history", JSONArray(state.history.take(HISTORY_LIMIT).map {
                JSONObject().put("id", it.id).put("deviceName", it.deviceName)
                    .put("mac", it.mac).put("ip", it.ip).put("port", it.port)
                    .put("mode", it.mode.name).put("serverName", it.serverName)
                    .put("serverId", it.serverId)
                    .put("success", it.success).put("message", it.message).put("timestampMs", it.timestampMs)
            }))
        write(json.toString())
    }

    fun load(): AppUiState {
        val raw = read() ?: return AppUiState()
        val json = try { JSONObject(raw) } catch (_: JSONException) { return AppUiState() }
        val settings = json.optJSONObject("directSettings") ?: JSONObject()
        val defaults = DirectWolSettings()
        val direct = DirectWolSettings(
            settings.textOrNull("defaultBroadcast")?.takeIf(MacUtils::isValidIpv4) ?: defaults.defaultBroadcast,
            settings.optInt("defaultPort", defaults.defaultPort).coerceIn(1, 65535),
            settings.optInt("repeatCount", defaults.repeatCount).coerceIn(1, 10)
        )
        val mode = WakeMode.entries.find { it.name == json.optString("mode") } ?: WakeMode.DIRECT
        return AppUiState(
            mode = mode, activeServerId = json.textOrNull("activeServerId"), directSettings = direct,
            pinnedWidgetDeviceId = json.textOrNull("pinnedWidgetDeviceId"),
            draftIp = if (mode == WakeMode.DIRECT) direct.defaultBroadcast else defaults.defaultBroadcast,
            draftPort = if (mode == WakeMode.DIRECT) direct.defaultPort.toString() else "9",
            savedDevices = json.records("savedDevices") {
                it.device(it.optString("source", "local"), if (it.isNull("lastWokenAt")) null else it.getLong("lastWokenAt"))
            },
            serverDevices = json.records("cachedServerDevices") {
                it.device("server", if (it.isNull("lastWokenAt")) null else it.getLong("lastWokenAt"))
            },
            servers = json.records("servers") {
                ServerProfile(
                    it.getString("id"), it.getString("name"), it.getString("baseUrl"), it.getString("apiKey"),
                    it.optString("lastHostname", ""),
                    if (it.isNull("lastConnectedOk")) null else it.getBoolean("lastConnectedOk")
                )
            },
            history = json.records("history") {
                WakeHistoryItem(
                    it.getString("id"), it.getString("deviceName"), it.getString("mac"), it.getString("ip"),
                    it.getInt("port"), WakeMode.valueOf(it.getString("mode")), it.textOrNull("serverName"),
                    it.getBoolean("success"), it.getString("message"), it.getLong("timestampMs"),
                    it.textOrNull("serverId")
                )
            }.take(HISTORY_LIMIT)
        )
    }

    fun resolveQuickTarget(state: AppUiState = load()): QuickWakeTarget? {
        val devices = state.savedDevices + state.serverDevices
        val selected = devices.firstOrNull { it.id == state.pinnedWidgetDeviceId }
            ?: devices.firstOrNull { it.favorite }
            ?: devices.firstOrNull() ?: return null
        if (selected.source != "server") return QuickWakeTarget(selected, WakeMode.DIRECT, null)
        val server = state.activeServer
        if (server == null) {
            val local = state.savedDevices.filter { it.source != "server" }
            val fallback = local.firstOrNull { it.favorite } ?: local.firstOrNull()
            if (fallback != null) return QuickWakeTarget(fallback, WakeMode.DIRECT, null)
        }
        return QuickWakeTarget(selected, WakeMode.SERVER, server)
    }

    // A damaged record should not discard unrelated profiles or history.
    private fun <T> JSONObject.records(key: String, decode: (JSONObject) -> T): List<T> {
        val array = optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            try { decode(item) } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
        }
    }
}
