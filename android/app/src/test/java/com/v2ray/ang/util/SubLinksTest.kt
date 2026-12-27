package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.net.URI

class SubLinksTest {
    private fun one(text: String) = SubLinks.find(text).single()

    @Test
    fun findsWhatPeoplePaste() {
        val url = "https://a.example/s/abc?token=1&flag=v2ray"
        assertEquals(url, one("\u200B  $url \r\n"))
        assertEquals(url, one("Link của bạn: $url."))
        assertEquals(url, one("\"$url\""))
        assertEquals("$url#Gói [VIP] 50%", one("$url#Gói [VIP] 50%"))
        assertEquals("http://1.2.3.4:2096/sub/x", one("http://1.2.3.4:2096/sub/x"))
        assertEquals("HTTPS://A.example/s", one("HTTPS://A.example/s"))
        assertEquals(listOf(url, "https://b.example/x"), SubLinks.find("$url\nhttps://b.example/x\n$url"))
        assertEquals(listOf(url, "https://b.example/x"), SubLinks.find("$url https://b.example/x"))
    }

    @Test
    fun unwrapsLinksForOtherApps() {
        val encoded = "https%3A%2F%2Fa.example%2Fs%3Ftoken%3D1%26flag%3Dx"
        val url = "https://a.example/s?token=1&flag=x"
        assertEquals("$url#My plan", one("clash://install-config?url=$encoded&name=My%20plan"))
        assertEquals("$url#VN", one("sing-box://import-remote-profile?url=$encoded#VN"))
        assertEquals(url, one("v2rayng://install-config?url=$url"))
        assertEquals("$url#VN", one("hiddify://import/$url#VN"))
        assertEquals(url, one("sub://" + Base64Util.encode(url)))
    }

    @Test
    fun leavesServersAndConfigurationsAlone() {
        assertEquals(emptyList<String>(), SubLinks.find("vless://id@h:443?path=https://x.example/#a\nhello\nhttps://\nssh://x"))
        assertEquals(emptyList<String>(), SubLinks.find("{\n\"dns\": \"https://1.1.1.1/dns-query\"\n}"))
        assertEquals(emptyList<String>(), SubLinks.find(null))
    }

    @Test
    fun namesInLinksMayHoldAnything() {
        val uri = URI(Utils.fixIllegalUrl("vless://id@[2001:db8::1]:443?path=/a|b&x={1}#🇻🇳 [VIP] 50% \"#1\" <a>^\\ %20ok"))
        assertEquals("🇻🇳 [VIP] 50% \"#1\" <a>^\\  ok", uri.fragment)
        assertEquals("path=/a|b&x={1}", uri.query)
        assertEquals("[2001:db8::1]", uri.host)
    }
}
