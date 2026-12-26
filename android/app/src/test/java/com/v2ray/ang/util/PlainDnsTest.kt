package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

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
}
