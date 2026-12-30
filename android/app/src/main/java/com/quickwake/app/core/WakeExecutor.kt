package com.quickwake.app.core

import java.util.UUID
import kotlinx.coroutines.CancellationException

class WakeExecutor(
    private val storage: LocalStorage,
    private val wol: WolSender = WolSender(),
    private val api: ServerApiClient = ServerApiClient()
) {
    suspend fun wakeQuickTarget(): Result<Pair<String, String>> {
        try {
            val state = storage.load()
            val target = storage.resolveQuickTarget(state)
                ?: return Result.failure(IllegalStateException("请先保存设备"))
            val device = target.device
            val server = target.server
            val name = device.name.ifBlank { device.mac }
            val direct = target.mode == WakeMode.DIRECT
            val ip = if (direct) device.ip.ifBlank { state.directSettings.defaultBroadcast } else device.ip
            val result = when {
                direct -> wol.sendPackets(device.mac, ip, device.port, state.directSettings.repeatCount)
                    .map { "已发送 ${it.size} 个魔术包" }
                server != null -> api.wakeRemote(server, device.mac, ip, device.port, device.id, name)
                else -> Result.failure(IllegalStateException("请先配置服务端"))
            }
            val entry = WakeHistoryItem(
                UUID.randomUUID().toString(), name, device.mac, ip, device.port, target.mode,
                server?.name, result.isSuccess, result.getOrElse { it.message ?: "发送失败" },
                System.currentTimeMillis(), server?.id
            )
            // Read again after I/O: the user may have edited the target or switched servers.
            storage.update { latest ->
                val devices = if (direct && result.isSuccess) latest.savedDevices.map {
                    if (it.id == device.id && it.mac == device.mac) it.copy(lastWokenAt = entry.timestampMs) else it
                } else latest.savedDevices
                latest.copy(savedDevices = devices, history = (listOf(entry) + latest.history).take(HISTORY_LIMIT))
            }
            return result.map { name to it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }
}

internal fun QuickWakeTarget.subtitle(): String {
    val route = if (mode == WakeMode.DIRECT) "直连" else server?.name ?: "服务端"
    return if (device.ip.isBlank()) route else "$route · ${device.ip}"
}
