package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.TuneResult
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean
import com.v2ray.ang.dto.V2rayConfig.RoutingBean.RulesBean
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NetworkTuningTest {
    private fun config(network: String = "ws") = V2rayConfig(
        log = V2rayConfig.LogBean(),
        inbounds = arrayListOf(),
        outbounds = arrayListOf(
            OutboundBean(
                tag = AppConfig.TAG_PROXY, protocol = "vless",
                settings = OutboundBean.OutSettingsBean(address = "a.example", port = 443),
                streamSettings = OutboundBean.StreamSettingsBean(network = network).apply {
                    if (network == "ws") wsSettings = OutboundBean.StreamSettingsBean.WsSettingsBean()
                }
            ),
            OutboundBean(tag = AppConfig.TAG_DIRECT, protocol = "freedom"),
        ),
        routing = V2rayConfig.RoutingBean("AsIs", rules = arrayListOf(RulesBean(outboundTag = "dns-out", port = "53"), RulesBean(outboundTag = AppConfig.TAG_PROXY, port = "0-65535"))),
    ).apply { policy = V2rayConfig.PolicyBean(mapOf("8" to V2rayConfig.PolicyBean.LevelBean(connIdle = 300))) }

    @Test
    fun `long lived connections`() {
        val config = config()
        NetworkTuning.apply(config, keepAlive = true, boost = false, blockQuic = false)
        val stream = config.outbounds.first().streamSettings!!
        assertEquals(30, stream.wsSettings?.heartbeatPeriod)
        assertEquals(30, stream.sockopt?.tcpKeepAliveIdle)
        assertEquals(30_000, stream.sockopt?.tcpUserTimeout)
        assertEquals(1800, config.policy?.levels?.get("8")?.connIdle)
        assertNull(config.outbounds[1].streamSettings?.sockopt?.tcpKeepAliveIdle, "direct traffic stays as it is")
    }

    @Test
    fun `udp transports get no tcp options`() {
        val config = config("kcp")
        NetworkTuning.apply(config, keepAlive = true, boost = false, blockQuic = false)
        assertNull(config.outbounds.first().streamSettings?.sockopt)
    }

    @Test
    fun `everything off changes nothing`() {
        val config = config()
        NetworkTuning.apply(config, keepAlive = false, boost = false, blockQuic = false)
        assertEquals(config(), config)
    }

    @Test
    fun `quic is blocked after dns and before the proxy`() {
        val config = config()
        NetworkTuning.apply(config, keepAlive = false, boost = false, blockQuic = true)
        assertEquals(listOf("dns-out", AppConfig.TAG_BLOCKED, AppConfig.TAG_PROXY), config.routing.rules.map { it.outboundTag })
        assertEquals("443", config.routing.rules[1].port)
        assertEquals("udp", config.routing.rules[1].network)
    }

    @Test
    fun `mux has to win clearly`() {
        assertTrue(TuneResult.muxIsBetter(600, 200))
        assertTrue(TuneResult.muxIsBetter(-1, 200))
        assertFalse(TuneResult.muxIsBetter(200, 190))
        assertFalse(TuneResult.muxIsBetter(200, -1))
    }
}
