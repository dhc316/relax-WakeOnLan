package com.quickwake.app.core

enum class WakeMode { DIRECT, SERVER }
enum class WakeVisualState { IDLE, SENDING, SUCCESS, ERROR }
enum class DrawerTab { SAVED, SERVER_ONLINE, HISTORY }

data class SavedDevice(
    val id: String,
    val name: String,
    val mac: String,
    val ip: String = "255.255.255.255",
    val port: Int = 9,
    val note: String = "",
    val favorite: Boolean = false,
    val lastWokenAt: Long? = null,
    val source: String = "local", // "local" or "server"
    val probePort: Int? = null
)

data class ServerProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val lastHostname: String = "",
    val lastConnectedOk: Boolean? = null
)

data class OnlineLanDevice(
    val ip: String,
    val mac: String,
    val hostname: String,
    val online: Boolean = true,
    val lastSeen: String = "",
    val savedDeviceId: String? = null,
    val reachability: String = "arp_cache",
    val arpState: String = "arp_cache"
)

data class WakeSchedule(
    val id: String,
    val name: String,
    val deviceId: String?,
    val mac: String,
    val ip: String,
    val port: Int,
    val cron: String,
    val enabled: Boolean,
    val nextRunAt: String? = null,
    val lastRunAt: String? = null,
    val lastStatus: String? = null,
    val lastMessage: String? = null
)

data class QuickWakeTarget(val device: SavedDevice, val mode: WakeMode, val server: ServerProfile?)

data class WakeHistoryItem(
    val id: String,
    val deviceName: String,
    val mac: String,
    val ip: String,
    val port: Int,
    val mode: WakeMode,
    val serverName: String? = null,
    val success: Boolean,
    val message: String,
    val timestampMs: Long,
    val serverId: String? = null
)

data class LanResult(val devices: List<OnlineLanDevice>, val warning: String? = null)

data class DirectWolSettings(
    val defaultBroadcast: String = "255.255.255.255",
    val defaultPort: Int = 9,
    val repeatCount: Int = 3
)

data class AppUiState(
    val mode: WakeMode = WakeMode.DIRECT,
    val selectedDeviceId: String? = null,
    val draftName: String = "",
    val draftMac: String = "",
    val draftIp: String = "255.255.255.255",
    val draftPort: String = "9",
    val savedDevices: List<SavedDevice> = emptyList(),
    val serverDevices: List<SavedDevice> = emptyList(),
    val onlineLanDevices: List<OnlineLanDevice> = emptyList(),
    val history: List<WakeHistoryItem> = emptyList(),
    val servers: List<ServerProfile> = emptyList(),
    val activeServerId: String? = null,
    val directSettings: DirectWolSettings = DirectWolSettings(),
    val wakeState: WakeVisualState = WakeVisualState.IDLE,
    val wakeStatusText: String = "点击一键唤醒",
    val isRefreshingServer: Boolean = false,
    val isScanningLan: Boolean = false,
    val serverStatusText: String = "未连接服务端",
    val serverConnected: Boolean = false,
    val toastMessage: String? = null,
    val lanWarning: String? = null,
    val deviceStatuses: Map<String, Boolean> = emptyMap(),
    val isWaitingOnline: Boolean = false,
    val hostConfirmedOnline: Boolean = false,
    val draftProbePort: String = "",
    val schedules: List<WakeSchedule> = emptyList(),
    val pinnedWidgetDeviceId: String? = null
) {
    val activeServer: ServerProfile?
        get() = servers.firstOrNull { it.id == activeServerId } ?: servers.firstOrNull()
}
