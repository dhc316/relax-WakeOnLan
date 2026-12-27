package com.quickwake.app.core

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WolSenderTest {
    private val mac = "00:1A:2B:80:FE:FF"
    private val global = "255.255.255.255"

    @Test fun normalizesCompleteMacsAndFormatsTyping() {
        listOf("001a2b80feff", " 00-1A-2B-80-fe-ff ", "001A.2b80.feff", mac).forEach {
            assertEquals(mac, MacUtils.normalize(it))
            assertTrue(MacUtils.isValid(it))
        }
        listOf("", "00:1a", "00-1A:2B-80-FE-FF", "001a2b80feff00", "001a2b80fefg").forEach {
            assertNull(MacUtils.normalize(it))
        }
        assertEquals("00:1A:2", MacUtils.formatInput("00-1a.2"))
        assertEquals(mac, MacUtils.formatInput("00 1a 2b 80 fe ff 99"))
        assertEquals("", MacUtils.formatInput("zzz"))
    }

    @Test fun verifiesEveryByteOfMagicPacket() {
        val packet = MacUtils.buildMagicPacket(mac)
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { -1 }, packet.copyOfRange(0, 6))
        repeat(16) {
            val offset = 6 + it * 6
            assertArrayEquals(byteArrayOf(0, 26, 43, -128, -2, -1), packet.copyOfRange(offset, offset + 6))
        }
        assertThrows(IllegalArgumentException::class.java) { MacUtils.buildMagicPacket("AA") }
    }

    @Test fun validatesIpv4AndDeduplicatesTargetsInOrder() {
        listOf("0.0.0.0", "192.168.0.1", global).forEach { assertTrue(MacUtils.isValidIpv4(it)) }
        listOf("", "localhost", "0.1.2", "10.1.1.256", "1.2.3.-1", "1.2.3.+4", "1..3.4", "010.0.0.1")
            .forEach { assertFalse(MacUtils.isValidIpv4(it)) }
        assertEquals(listOf("10.0.1.8", "10.0.1.255", global), MacUtils.deriveBroadcastTargets("10.0.1.8"))
        assertEquals(listOf("10.0.1.255", global), MacUtils.deriveBroadcastTargets("10.0.1.255"))
        assertEquals(listOf(global), MacUtils.deriveBroadcastTargets(global))
        assertEquals(listOf(global), MacUtils.deriveBroadcastTargets(""))
    }

    @Test fun sendsExactlyRepeatPacketsPerAddress() = runBlocking {
        val sent = mutableListOf<String>()
        val wol = WolSender {
            assertArrayEquals(MacUtils.buildMagicPacket(mac), it.data)
            assertEquals(7, it.port)
            sent.add(it.address.hostAddress!!)
        }
        val targets = wol.sendDirect(mac, "10.1.2.3", port = 7, repeat = 2).getOrThrow()
        assertEquals(listOf("10.1.2.3", "10.1.2.255", global), targets)
        assertEquals(targets.flatMap { listOf(it, it) }, sent)
    }

    @Test fun failedUnicastDoesNotSkipBroadcastsOrLosePartialSuccess() = runBlocking {
        val attempts = mutableListOf<String>()
        val sender = WolSender {
            val ip = it.address.hostAddress!!
            attempts.add(ip)
            if (ip == "10.1.2.3") throw IOException("unreachable")
        }
        assertEquals(listOf("10.1.2.255", global),
            sender.sendDirect(mac, "10.1.2.3", repeat = 1).getOrThrow())
        assertEquals(listOf("10.1.2.3", "10.1.2.255", global), attempts)
        var n = 0
        val partial = WolSender { if (++n > 1) throw IOException("offline") }
        assertEquals(listOf(global), partial.sendDirect(mac, global).getOrThrow())
    }

    @Test fun invalidInputsNeverSendAndNetworkFailuresPropagate() = runBlocking {
        var calls = 0
        val wol = WolSender { calls++; throw IOException("offline") }
        assertTrue(wol.sendDirect("BAD", global).isFailure)
        assertTrue(wol.sendDirect(mac, "bad").isFailure)
        for (p in listOf(0, 65536)) assertTrue(wol.sendDirect(mac, global, port = p).isFailure)
        for (n in listOf(0, 11)) assertTrue(wol.sendDirect(mac, global, repeat = n).isFailure)
        assertEquals(0, calls)
        assertEquals("offline", wol.sendDirect(mac, global).exceptionOrNull()?.message)
        assertEquals(1, calls)
    }
}
