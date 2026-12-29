package com.quickwake.app.core

import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MacUtils {
    private const val GLOBAL = "255.255.255.255"
    private val macPattern = Regex(
        "[0-9a-fA-F]{12}|[0-9a-fA-F]{2}([:.\\-])[0-9a-fA-F]{2}(?:\\1[0-9a-fA-F]{2}){4}|" +
            "[0-9a-fA-F]{4}(?:\\.[0-9a-fA-F]{4}){2}"
    )

    fun normalize(raw: String): String? = raw.trim().takeIf(macPattern::matches)?.let(::formatInput)

    fun formatInput(raw: String): String = raw.asSequence()
        .filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        .take(12).joinToString("").uppercase().chunked(2).joinToString(":")

    fun isValid(raw: String): Boolean = normalize(raw) != null

    fun isValidIpv4(raw: String): Boolean {
        val parts = raw.trim().split('.')
        return parts.size == 4 && parts.all {
            it.length in 1..3 && (it.length == 1 || it[0] != '0') &&
                it.all { c -> c in '0'..'9' } && it.toInt() <= 255
        }
    }

    fun buildMagicPacket(mac: String): ByteArray {
        val address = requireNotNull(normalize(mac)) { "MAC 地址格式错误" }
            .split(':').map { it.toInt(16).toByte() }
        return ByteArray(102) { if (it < 6) 0xFF.toByte() else address[it % 6] }
    }

    fun isUnicastProbeIp(raw: String): Boolean {
        val ip = raw.trim()
        if (!isValidIpv4(ip)) return false
        val last = ip.substringAfterLast('.').toIntOrNull() ?: return false
        return last != 0 && last != 255 && ip != GLOBAL
    }

    fun deriveBroadcastTargets(targetIp: String): List<String> {
        val ip = targetIp.trim().ifEmpty { GLOBAL }
        require(isValidIpv4(ip)) { "IPv4 地址格式错误" }
        return listOf(ip, ip.substringBeforeLast('.') + ".255", GLOBAL).distinct()
    }

    internal fun activeInterfaceBroadcasts(): List<String> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { addr ->
                val bcast = addr.broadcast as? Inet4Address ?: return@mapNotNull null
                val host = addr.address as? Inet4Address ?: return@mapNotNull null
                if (host.isLoopbackAddress || host.isLinkLocalAddress) null else bcast.hostAddress
            }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }
}

object HostProber {
    private val defaultPorts = listOf(445, 3389, 135, 22, 80, 443)

    suspend fun probe(ip: String, timeoutMs: Int = 900): Boolean = withContext(Dispatchers.IO) {
        if (!MacUtils.isUnicastProbeIp(ip)) return@withContext false
        val clean = ip.trim()
        for (port in defaultPorts) {
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(clean, port), timeoutMs)
                }
                return@withContext true
            } catch (_: ConnectException) {
                // TCP RST confirms host network stack is alive!
                return@withContext true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Timeout or unreachable on this port; try next candidate
            }
        }
        false
    }
}

class WolSender(private val sender: ((DatagramPacket) -> Unit)? = null) {
    suspend fun sendDirect(
        mac: String, targetIp: String, port: Int = 9, repeat: Int = 3
    ): Result<List<String>> = sendPackets(mac, targetIp, port, repeat).map { it.distinct() }

    internal suspend fun sendPackets(
        mac: String, targetIp: String, port: Int, repeat: Int
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            require(port in 1..65535) { "端口必须在 1–65535 之间" }
            require(repeat in 1..10) { "连发包数必须在 1–10 之间" }
            val bytes = MacUtils.buildMagicPacket(mac)
            val baseTargets = MacUtils.deriveBroadcastTargets(targetIp)
            val targets = if (sender == null && (targetIp.isBlank() || targetIp.trim() == "255.255.255.255")) {
                (baseTargets + MacUtils.activeInterfaceBroadcasts()).distinct()
            } else {
                baseTargets
            }
            val sent = mutableListOf<String>()
            var failure: Exception? = null
            fun transmit(send: (DatagramPacket) -> Unit) {
                for (ip in targets) {
                    try {
                        val packet = DatagramPacket(bytes, bytes.size, InetAddress.getByName(ip), port)
                        repeat(repeat) {
                            send(packet)
                            sent.add(ip)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = e
                    }
                }
            }
            if (sender != null) {
                transmit(sender)
            } else {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    transmit(socket::send)
                }
            }
            if (sent.isEmpty()) throw checkNotNull(failure)
            Result.success(sent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
