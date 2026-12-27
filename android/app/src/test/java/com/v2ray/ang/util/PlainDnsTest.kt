package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread

class PlainDnsTest {
    private fun hex(text: String) = text.filterNot(Char::isWhitespace).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `asks for a name`() {
        assertArrayEquals(hex("1234 0100 0001 0000 0000 0000 01 61 02 7678 00 0001 0001"), PlainDns.question(0x1234, "a.vx", 1))
        assertThrows(IllegalArgumentException::class.java) { PlainDns.question(1, "a..b", 1) }
    }

    @Test
    fun `reads the addresses behind an alias`() {
        val answer = "1234 8180 0001 0003 0000 0000 01 61 02 7678 00 0001 0001" +
            "c00c 0005 0001 0000003c 0004 01 62 c00e" +
            "c022 0001 0001 0000003c 0004 01020304" +
            "c022 001c 0001 0000003c 0010 20010db8000000000000000000000001"
        assertEquals(listOf("1.2.3.4", "2001:db8:0:0:0:0:0:1"), PlainDns.addresses(hex(answer)).map { it.hostAddress })
        // Cut off by a broken network: no address, and no endless loop.
        assertThrows(Exception::class.java) { PlainDns.addresses(hex(answer.take(80))) }
    }

    @Test
    fun `asks all servers at once and again when a packet is lost`() {
        val silent = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val server = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val thread = thread {
            var asked = 0
            runCatching {
                while (true) {
                    val packet = DatagramPacket(ByteArray(512), 512).also(server::receive)
                    // The first question for IPv4 and the one for IPv6 get lost.
                    if (++asked <= 2) continue
                    val isV4 = packet.data[packet.length - 3].toInt() == 1
                    val question = packet.data.copyOf(packet.length)
                    val answer = question + if (isV4) hex("c00c 0001 0001 0000003c 0004 01020304") else hex("")
                    answer[2] = 0x81.toByte()
                    answer[7] = if (isV4) 1 else 0
                    server.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                }
            }
        }
        DatagramSocket().use { socket ->
            val from = System.nanoTime()
            val found = PlainDns.ask(socket, listOf(silent, server).map { it.localSocketAddress as InetSocketAddress }, "a.vx")
            assertEquals(listOf("1.2.3.4"), found.map { it.hostAddress })
            assertTrue(System.nanoTime() - from < 1_500_000_000)
        }
        silent.close()
        server.close()
        thread.join()
    }
}
