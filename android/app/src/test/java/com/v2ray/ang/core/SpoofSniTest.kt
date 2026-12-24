package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean.StreamSettingsBean
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.TrojanFmt
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.ui.mobile.server.ServerUiState
import com.v2ray.ang.util.LogUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

class SpoofSniTest {

    private fun profile(block: ProfileItem.() -> Unit = {}) = ProfileItem.create(EConfigType.VLESS).apply {
        remarks = "neko"
        server = "www.speedtest.net"
        serverPort = "443"
        password = "12345678-1234-1234-1234-1234567890ab"
        method = "none"
        network = "tcp"
        security = AppConfig.TLS
        sni = "real.example.com"
        block()
    }

    private fun stream(
        security: String = AppConfig.TLS,
        network: String = "tcp",
        sni: String? = "real.example.com",
        alpn: List<String>? = null,
        mask: String? = null,
    ) = StreamSettingsBean(network = network, security = security).apply {
        val tls = StreamSettingsBean.TlsSettingsBean(serverName = sni, alpn = alpn)
        if (security == AppConfig.TLS) tlsSettings = tls else realitySettings = tls
        finalmask = mask?.let { JsonParser.parseString(it).asJsonObject }
    }

    private fun spoofOf(stream: StreamSettingsBean, profile: ProfileItem, auto: Boolean = false): String? {
        SpoofSni.apply(stream, profile, auto)
        return stream.tlsSettings?.spoof
    }

    @Test
    fun ownDomainIsWrittenTheWayTheCoreReadsIt() {
        val stream = stream()
        SpoofSni.apply(stream, profile { spoof = "www.speedtest.net"; spoofTtl = 5 }, auto = false)

        val tls = JsonParser.parseString(JsonUtil.toJson(stream)).asJsonObject.getAsJsonObject("tlsSettings")
        assertEquals("www.speedtest.net", tls.get("spoof").asString)
        assertEquals("decoy222", tls.get("spoofMethod").asString)
        assertEquals(5, tls.get("spoofTTL").asInt)
        assertEquals("real.example.com", tls.get("serverName").asString)
    }

    @Test
    fun configWithoutSpoofHasNoSpoofKeys() {
        val stream = stream()
        assertNull(spoofOf(stream, profile { server = "front.example.org" }))
        assertFalse(requireNotNull(JsonUtil.toJson(stream)).contains("spoof"))
    }

    @Test
    fun rawSocketMethodsAreReplacedAndLoseTheirTtl() {
        val stream = stream()
        SpoofSni.apply(stream, profile { spoof = "a.example.org"; spoofMethod = "wrong-sequence"; spoofTtl = 5 }, auto = false)
        assertEquals("decoy222", stream.tlsSettings?.spoofMethod)
        assertNull(stream.tlsSettings?.spoofTTL)
    }

    @Test
    fun connectionsTheDecoyCannotRunOnAreLeftAlone() {
        val own = profile { spoof = "a.example.org" }
        assertEquals("a.example.org", spoofOf(stream(), own))
        assertNull(spoofOf(stream(sni = "A.example.org"), own))
        assertNull(spoofOf(stream(sni = null), own))
        assertNull(spoofOf(stream(sni = "1.2.3.4"), own))
        assertNull(spoofOf(stream(network = "kcp"), own))
        assertNull(spoofOf(stream(network = "hysteria"), own))
        assertNull(spoofOf(stream(alpn = listOf("h3")), own))
        assertNull(spoofOf(stream(mask = """{"tcp":[{"type":"fragment"}]}"""), own))
        assertEquals("a.example.org", spoofOf(stream(mask = """{"udp":[{"type":"noise"}]}"""), own))
        assertNull(spoofOf(stream(), profile { spoof = "1.2.3.4" }))
    }

    @Test
    fun realityIsNeverSpoofed() {
        val stream = stream(security = AppConfig.REALITY)
        SpoofSni.apply(stream, profile { security = AppConfig.REALITY; spoof = "a.example.org" }, auto = true)
        assertNull(stream.realitySettings?.spoof)
    }

    @Test
    fun autoUsesTheAddressOnlyWhenItIsAnotherDomain() {
        val other = profile { server = "front.example.org" }
        assertNull(spoofOf(stream(), other, auto = false))
        assertEquals("front.example.org", spoofOf(stream(), other, auto = true))
        assertNull(spoofOf(stream(), profile { server = "real.example.com" }, auto = true))
        assertNull(spoofOf(stream(), profile { server = "104.16.1.1" }, auto = true))
        assertNull(spoofOf(stream(), profile { server = "2606:4700::1" }, auto = true))
        assertEquals("own.example.org", spoofOf(stream(), profile { spoof = "own.example.org" }, auto = true))
    }

    @Test
    fun speedtestAddressGetsItsDecoyByItself() {
        for (auto in listOf(false, true)) {
            val stream = stream()
            SpoofSni.apply(stream, profile { server = " WWW.speedtest.net" }, auto)
            assertEquals("www.speedtest.net", stream.tlsSettings?.spoof)
            assertEquals("decoy222", stream.tlsSettings?.spoofMethod)
            assertEquals(1, stream.tlsSettings?.spoofTTL)
            assertNull(spoofOf(stream(), profile { spoofMethod = SpoofSni.METHOD_OFF }, auto))
        }
        assertEquals("own.example.org", spoofOf(stream(), profile { spoof = "own.example.org" }))
        assertTrue(SpoofSni.isPreset(profile()))
        assertFalse(SpoofSni.isPreset(profile { spoofMethod = SpoofSni.METHOD_OFF }))
        assertFalse(SpoofSni.isPreset(profile { sni = "www.speedtest.net" }))
        assertFalse(SpoofSni.isPreset(profile { security = "" }))
        assertFalse(SpoofSni.isPreset(profile { server = "speedtest.net" }))
    }

    @Test
    fun editorShowsAndKeepsTheChoice() {
        val opened = ServerUiState.from(profile())
        assertTrue(opened.spoofEnabled)
        assertEquals("www.speedtest.net", opened.spoof)
        assertEquals("1", opened.spoofTtl)
        assertEquals(1, opened.toProfileItem(profile()).spoofTtl)

        opened.spoofEnabled = false
        val off = opened.toProfileItem(profile())
        assertNull(off.spoof)
        assertEquals(SpoofSni.METHOD_OFF, off.spoofMethod)
        assertFalse(ServerUiState.from(off).spoofEnabled)

        val typed = ServerUiState.from(profile { server = "a.example.org" })
        assertFalse(typed.isSpoofPreset)
        typed.address = "www.speedtest.net"
        assertTrue(typed.isSpoofPreset)
        typed.enableSpoof()
        assertEquals("www.speedtest.net" to "1", typed.spoof to typed.spoofTtl)
    }

    @Test
    fun clearRemovesTheDecoy() {
        val stream = stream()
        SpoofSni.apply(stream, profile { spoof = "a.example.org"; spoofTtl = 4 }, auto = false)
        SpoofSni.clear(stream)
        assertFalse(requireNotNull(JsonUtil.toJson(stream)).contains("spoof"))
    }

    @Test
    fun editorCheckNamesTheProblem() {
        assertNull(SpoofSni.findProblem(profile()))
        assertNull(SpoofSni.findProblem(profile { spoof = "a.example.org" }))
        assertEquals(SpoofSni.Problem.BAD_DOMAIN, SpoofSni.findProblem(profile { spoof = "not a domain" }))
        assertEquals(SpoofSni.Problem.SAME_AS_SNI, SpoofSni.findProblem(profile { spoof = "real.example.com" }))
        assertEquals(SpoofSni.Problem.NEEDS_SNI, SpoofSni.findProblem(profile { spoof = "a.example.org"; sni = ""; server = "1.2.3.4" }))
        assertEquals(SpoofSni.Problem.NEEDS_TCP, SpoofSni.findProblem(profile { spoof = "a.example.org"; network = "kcp" }))
        assertEquals(SpoofSni.Problem.BAD_TTL, SpoofSni.findProblem(profile { spoof = "a.example.org"; spoofTtl = 300 }))
        assertEquals(
            SpoofSni.Problem.HAS_TCP_MASK,
            SpoofSni.findProblem(profile { spoof = "a.example.org"; finalMask = """{"tcp":[{"type":"fragment"}]}""" })
        )
    }

    @Test
    fun linksKeepTheSpoofFields() {
        val uri = AppConfig.VLESS + VlessFmt.toUri(profile {
            spoof = "a.example.org"; spoofMethod = "decoy222"; spoofCount = 2; spoofTtl = 6
        })
        assertTrue(uri.contains("spoof=a.example.org"))
        assertTrue(uri.contains("spoofMethod=decoy222"))
        val parsed = requireNotNull(VlessFmt.parse(uri))
        assertEquals("a.example.org", parsed.spoof)
        assertEquals("decoy222", parsed.spoofMethod)
        assertEquals(2, parsed.spoofCount)
        assertEquals(6, parsed.spoofTtl)

        assertFalse(VlessFmt.toUri(profile()).contains("spoof"))
    }

    @Test
    fun badLinkValuesAreDropped() {
        val parsed = TrojanFmt.parse(
            "trojan://pw@www.speedtest.net:443?security=tls&sni=real.example.com&spoof=a.example.org&spoofTTL=999&spoofCount=x#t"
        )
        assertNotNull(parsed)
        assertEquals("a.example.org", parsed.spoof)
        assertNull(parsed.spoofTtl)
        assertNull(parsed.spoofCount)
    }

    private companion object {
        /** Rejected decoys are logged through LogUtil; silence it so no Android or MMKV call runs. */
        @BeforeAll
        @JvmStatic
        fun silenceLogs() {
            LogUtil::class.java.getDeclaredField("cachedMinPriority").apply { isAccessible = true }.set(null, Int.MAX_VALUE)
        }
    }
}
