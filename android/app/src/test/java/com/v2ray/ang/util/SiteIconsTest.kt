package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SiteIconsTest {
    @Test
    fun `host is taken from web links only`() {
        assertEquals("sub.nekovpn.org", SiteIcons.hostOf("https://Sub.NekoVPN.org:8443/s/secret?x=1"))
        assertEquals("nekovpn.org", SiteIcons.hostOf("https://nekovpn.org/sub/abc/vnpt#NEKOVPN.ORG Nền 0 đ Vinaphone :3"))
        assertEquals("nekovpn.org", SiteIcons.hostOf("https://nekovpn.org/sub/abc/vnpt#NEKOVPN.ORG%20N%E1%BB%81n%20:3"))
        assertEquals("nekovpn.org", SiteIcons.hostOf("https://nekovpn.org#a b"))
        assertEquals("", SiteIcons.hostOf("file:///etc/passwd"))
        assertEquals("", SiteIcons.hostOf("not a link"))
        assertEquals("", SiteIcons.hostOf(null))
    }

    @Test
    fun `the parent site is tried after the host`() {
        assertEquals(listOf("sub.nekovpn.org", "nekovpn.org"), SiteIcons.sites("sub.nekovpn.org"))
        assertEquals(listOf("nekovpn.org"), SiteIcons.sites("nekovpn.org"))
        assertEquals(listOf("a.b.example.com.vn", "example.com.vn"), SiteIcons.sites("a.b.example.com.vn"))
        assertEquals(listOf("10.0.0.1"), SiteIcons.sites("10.0.0.1"))
    }

    @Test
    fun `declared icons come before the default one`() {
        val page = """
            <LINK rel="shortcut icon" href='/fav.png?v=1&amp;b=2'><link rel=stylesheet href=a.css>
            <link href="https://cdn.example.com/touch.png" rel="apple-touch-icon">
            <link rel="icon" href="logo.svg"><link rel="mask-icon" href="m.png">
            <link rel="icon" href="data:image/png;base64,AAAA"><link rel="icon" href="http://plain.example/x.png">
        """
        assertEquals(
            listOf("https://cdn.example.com/touch.png", "https://x.org/fav.png?v=1&b=2", "https://x.org/favicon.ico"),
            SiteIcons.candidates("x.org", page)
        )
        assertEquals(listOf("https://x.org/favicon.ico"), SiteIcons.candidates("x.org", ""))
    }
}
