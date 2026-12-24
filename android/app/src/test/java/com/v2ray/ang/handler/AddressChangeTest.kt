package com.v2ray.ang.handler

import com.v2ray.ang.core.SpoofSni
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AddressChangeTest {
    private fun vless(edit: ProfileItem.() -> Unit = {}) = ProfileItem(
        configType = EConfigType.VLESS, server = "old.example.org", serverPort = "443",
        network = "ws", security = "tls", sni = "real.example.com"
    ).apply(edit)

    @Test
    fun `takes domains and addresses only`() {
        assertEquals("www.speedtest.net", AddressChange.parse(" www.speedtest.net. "))
        assertEquals("104.16.1.1", AddressChange.parse("104.16.1.1"))
        assertEquals("2606:4700::1", AddressChange.parse("[2606:4700::1]"))
        listOf("", "  ", "https://a.com", "a.com:443", "a.com/x", "300.1.1.1", "1.2.3", "a b.com", "speedtest", "[a.com]")
            .forEach { assertNull(AddressChange.parse(it), it) }
    }

    @Test
    fun `changes the address and nothing else`() {
        val profile = vless()
        AddressChange.apply(profile, "www.speedtest.net")
        assertEquals("www.speedtest.net", profile.server)
        assertEquals(vless { server = "www.speedtest.net" }.copy(description = profile.description, addedTime = profile.addedTime), profile)
        assertTrue(SpoofSni.isPreset(profile))
    }

    @Test
    fun `keeps the name the server is asked for`() {
        val bare = vless { sni = "" }
        AddressChange.apply(bare, "1.2.3.4")
        assertEquals("old.example.org", bare.sni)
        val hosted = vless { sni = ""; host = "host.example.com" }
        AddressChange.apply(hosted, "1.2.3.4")
        assertEquals("", hosted.sni)
    }

    @Test
    fun `switches the decoy on again for its address`() {
        val profile = vless { spoofMethod = SpoofSni.METHOD_OFF }
        AddressChange.apply(profile, "www.speedtest.net")
        assertTrue(SpoofSni.isPreset(profile))
    }

    @Test
    fun `knows which servers come first and which have no address`() {
        assertTrue(AddressChange.isMain(vless()))
        assertFalse(AddressChange.isMain(vless { security = "" }))
        assertFalse(AddressChange.isMain(vless { network = "grpc" }))
        assertTrue(AddressChange.canChange(vless { network = "grpc" }))
        assertFalse(AddressChange.canChange(vless { server = "" }))
        assertFalse(AddressChange.canChange(ProfileItem(configType = EConfigType.POLICYGROUP, server = "x.y")))
    }
}
