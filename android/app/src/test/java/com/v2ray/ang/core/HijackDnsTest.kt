package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.V2rayConfig.RoutingBean.RulesBean
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HijackDnsTest {
    private fun config(vararg rules: RulesBean) = V2rayConfig(
        log = V2rayConfig.LogBean(),
        inbounds = arrayListOf(
            V2rayConfig.InboundBean(tag = "socks", port = 10808, protocol = "socks"),
            V2rayConfig.InboundBean(tag = "tun", port = 0, protocol = "tun"),
        ),
        outbounds = arrayListOf(V2rayConfig.OutboundBean(tag = AppConfig.TAG_PROXY, protocol = "vless")),
        routing = V2rayConfig.RoutingBean(domainStrategy = "AsIs", rules = arrayListOf(*rules)),
    )

    private val direct = RulesBean(outboundTag = AppConfig.TAG_DIRECT, port = "0-65535")

    @Test
    fun `queries of every inbound go to the dns module before any other rule`() {
        val config = config(direct)
        CoreConfigManager.configureHijackDns(config, enabled = true)

        val rule = config.routing.rules.first()
        assertEquals("dns-out", rule.outboundTag)
        assertEquals("53", rule.port)
        assertEquals(listOf("socks", "tun"), rule.inboundTag)
        assertEquals(1, config.outbounds.count { it.tag == "dns-out" && it.protocol == "dns" })
        assertEquals(AppConfig.TAG_PROXY, config.outbounds.first().tag, "the proxy must stay the default outbound")
    }

    @Test
    fun `nothing is added twice when local dns already covers an inbound`() {
        val config = config(RulesBean(inboundTag = arrayListOf("tun"), outboundTag = "dns-out", port = "53"), direct)
        CoreConfigManager.configureHijackDns(config, enabled = true)
        assertEquals(listOf("socks"), config.routing.rules.first().inboundTag)

        CoreConfigManager.configureHijackDns(config, enabled = true)
        assertEquals(3, config.routing.rules.size)
        assertEquals(1, config.outbounds.count { it.tag == "dns-out" })
    }

    @Test
    fun `switched off it changes nothing`() {
        val config = config(direct)
        CoreConfigManager.configureHijackDns(config, enabled = false)
        assertEquals(listOf(direct), config.routing.rules.toList())
        assertTrue(config.outbounds.none { it.tag == "dns-out" })
    }

    @Test
    fun `private dns goes through the proxy before every other rule`() {
        val config = config(direct)
        CoreConfigManager.configurePrivateDns(config, balancerTag = null, enabled = true, ownServers = emptyList())
        assertEquals("853" to AppConfig.TAG_PROXY, config.routing.rules.first().let { it.port to it.outboundTag })
        CoreConfigManager.configurePrivateDns(config, balancerTag = "together", enabled = true, ownServers = emptyList())
        assertEquals("together" to null, config.routing.rules.first().let { it.balancerTag to it.outboundTag })
    }

    @Test
    fun `without a provider the own name servers refuse private dns`() {
        val config = config(direct)
        CoreConfigManager.configurePrivateDns(config, balancerTag = "together", enabled = true, ownServers = listOf("1.1.1.1"))
        val (own, others) = config.routing.rules
        assertEquals(listOf(listOf("1.1.1.1"), "853", AppConfig.TAG_BLOCKED, null), listOf(own.ip, own.port, own.outboundTag, own.balancerTag))
        assertEquals(listOf(null, "853", "together"), listOf(others.ip, others.port, others.balancerTag))
    }

    @Test
    fun `a dead tunnel tries another address of the server`() {
        val ips = listOf("1.1.1.1", "1.1.1.2", "2001:db8::1")
        assertEquals(ips, CoreConfigManager.turned(ips, 2))
        assertEquals(listOf("1.1.1.2", "1.1.1.1", "2001:db8::1"), CoreConfigManager.turned(ips, 1))
        assertEquals(emptyList<String>(), CoreConfigManager.turned(emptyList(), 1))
    }
}
