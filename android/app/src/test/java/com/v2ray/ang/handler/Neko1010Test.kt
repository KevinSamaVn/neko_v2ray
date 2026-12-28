package com.v2ray.ang.handler

import com.v2ray.ang.core.SpoofSni
import com.v2ray.ang.dto.PortalBackup
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue

class Neko1010Test {
    @Test
    fun `a data file must be there to its last byte`() {
        val file = File.createTempFile("geo", ".dat")
        try {
            // Two entries, of 3 and of 200 bytes.
            val whole = byteArrayOf(0x0A, 3, 1, 2, 3, 0x0A, 0xC8.toByte(), 1) + ByteArray(200)
            file.writeBytes(whole)
            assertTrue(AppResources.isWhole(file))
            for (cut in listOf(0, 1, 4, 6, whole.size - 1)) {
                file.writeBytes(whole.copyOf(cut))
                assertFalse(AppResources.isWhole(file), "$cut bytes")
            }
            file.writeText("<html>")
            assertFalse(AppResources.isWhole(file))
            file.delete()
            assertFalse(AppResources.isWhole(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `names and order do not make new servers`() {
        val a = "vless://id@a.vn:443?type=ws&spx=%2Fone#TIKTOK 10 GB"
        val b = "vless://id@b.vn:443?type=ws#B"
        val mark = SubscriptionMark.of("$a\n$b")
        assertEquals(mark, SubscriptionMark.of("$b\r\n${a.replace("10 GB", "9 GB").replace("one", "two")}\n"))
        assertNotEquals(mark, SubscriptionMark.of(a))
        assertNotEquals(mark, SubscriptionMark.of("$a\n${b.replace("b.vn", "c.vn")}"))
        assertNull(SubscriptionMark.of("<html>busy</html>"))
        assertNull(SubscriptionMark.of(null))
    }

    @Test
    fun `the daily backup never replaces that of another phone`() {
        val day = 24 * 3600L
        val now = 2_000_000_000L
        fun list(vararg at: Long) = at.map { PortalBackup(at = it) }
        fun due(list: List<PortalBackup>, vararg own: Long) = AccountBackup.isDue(list, own.toSet(), now * 1000)
        assertTrue(due(list()))
        assertTrue(due(list(now - 9)), "room for one more")
        assertFalse(due(list(now - 3 * day, now - 4 * day)), "both of another phone")
        assertTrue(due(list(now - day, now - 4 * day), now - day))
        assertFalse(due(list(now - 60, now - 4 * day), now - 60, now - 4 * day))
        assertEquals(0, AccountBackup.replaced(list(5), setOf(5)))
        assertEquals(4, AccountBackup.replaced(list(5, 4), setOf(5, 4)))
        assertEquals(5, AccountBackup.replaced(list(5, 4), setOf(5, 3)), "the own one, though newer")
        assertEquals(4, AccountBackup.replaced(list(5, 4), emptySet()), "by hand only")
    }

    @Test
    fun `the log keeps no key to a plan`() {
        val line = "2026-12-29 00:21:02.129 I/GoLog   ( 123): user 7f0c1a52-1111-4222-8333-123456789abc from https://a.vn/sub/AbCdEf_123-x#n to 1.2.3.4"
        assertEquals("user 7f0c1a52… from https://a.vn/sub/…#n to 1.2.3.4", LogBook.parse(listOf(line)).single().text)
    }

    @Test
    fun `what the terms cover`() {
        fun profile(server: String, change: ProfileItem.() -> Unit = {}) = ProfileItem(configType = EConfigType.VLESS, server = server).apply(change)
        assertTrue(Terms.covers(profile("www.TikTok.com"), false))
        assertTrue(Terms.covers(profile("my.vnpt.vn"), false))
        assertTrue(Terms.covers(profile("www.speedtest.net"), false))
        assertFalse(Terms.covers(profile("1.2.3.4"), false))
        assertTrue(Terms.covers(profile("1.2.3.4") { security = "tls"; sni = "a.vn"; spoof = "b.vn" }, false))
        val other = profile("zalo.vn") { security = "tls"; sni = "a.vn" }
        assertFalse(Terms.covers(other, false))
        assertTrue(Terms.covers(other, true))
        assertTrue(Terms.coversText("""{"tlsSettings":{"spoof": "b.vn"}}"""))
        assertFalse(Terms.coversText("""{"tlsSettings":{"spoof": ""}}"""))
    }

    @Test
    fun `old kernels`() {
        for (old in listOf("3.18.140", "4.4.302", "4.14.190", "4.16")) assertTrue(SpoofSni.isOldKernel(old), old)
        for (new in listOf("4.17", "4.19.191", "5.4.0", "6.6")) assertFalse(SpoofSni.isOldKernel(new), new)
    }
}
