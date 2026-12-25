package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.handler.MmkvManager

/** Connection settings that keep the tunnel alive longer and make it answer faster. */
object NetworkTuning {
    /** Probe a silent connection after this long, so that a mobile carrier's NAT does not forget it. */
    private const val KEEP_ALIVE_IDLE_S = 30
    private const val KEEP_ALIVE_INTERVAL_S = 10

    /** Give a connection up when nothing it sent was acknowledged for this long (Linux waits ~15 min). */
    private const val DEAD_AFTER_MS = 30_000

    /** CDNs close a WebSocket after 60 to 100 silent seconds. */
    private const val WS_HEARTBEAT_S = 30

    /** Push services stay silent for up to half an hour; the usual 300 s cut them every five minutes. */
    private const val LONG_IDLE_S = 1800
    private const val DEFAULT_IDLE_S = 300

    /** Xray-core gives phones only 4 KB per connection, which makes fast downloads stop and go. */
    private const val BUFFER_KB = 128

    private fun keepAlive() = MmkvManager.decodeSettingsBool(AppConfig.PREF_KEEP_ALIVE, AppConfig.DEFAULT_KEEP_ALIVE)

    internal fun apply(config: V2rayConfig) = apply(
        config = config,
        keepAlive = keepAlive(),
        boost = MmkvManager.decodeSettingsBool(AppConfig.PREF_NETWORK_BOOST, AppConfig.DEFAULT_NETWORK_BOOST),
        blockQuic = MmkvManager.decodeSettingsBool(AppConfig.PREF_BLOCK_QUIC, false),
    )

    internal fun apply(config: V2rayConfig, keepAlive: Boolean, boost: Boolean, blockQuic: Boolean) {
        val level = config.policy?.levels?.get(AppConfig.DEFAULT_LEVEL.toString())
        if (keepAlive) {
            config.getAllProxyOutbound().forEach(::keepAlive)
            level?.connIdle = LONG_IDLE_S
        }
        if (boost) {
            level?.bufferSize = BUFFER_KB
            config.dns?.serveStale = true
        }
        if (blockQuic) {
            // After the DNS rule, before every other one.
            val at = config.routing.rules.indexOfFirst { it.outboundTag != "dns-out" }.takeIf { it >= 0 } ?: config.routing.rules.size
            config.routing.rules.add(
                at,
                V2rayConfig.RoutingBean.RulesBean(network = "udp", port = "443", outboundTag = AppConfig.TAG_BLOCKED)
            )
        }
    }

    private fun keepAlive(outbound: OutboundBean) {
        val stream = outbound.streamSettings ?: return
        stream.wsSettings?.heartbeatPeriod = WS_HEARTBEAT_S
        if (stream.network == NetworkType.KCP.type || stream.network == NetworkType.HYSTERIA.type) return
        val sockopt = outbound.ensureSockopt()
        if (sockopt.tcpKeepAliveIdle == null) {
            sockopt.tcpKeepAliveIdle = KEEP_ALIVE_IDLE_S
            sockopt.tcpKeepAliveInterval = KEEP_ALIVE_INTERVAL_S
        }
        if (sockopt.tcpUserTimeout == null) sockopt.tcpUserTimeout = DEAD_AFTER_MS
    }

    /** The tunnel in front of the core must not cut a connection the core still keeps. */
    fun tunnelTcpTimeout(configured: Int): Int =
        if (keepAlive() && configured == DEFAULT_IDLE_S) LONG_IDLE_S else configured

    /** Seconds after which hev-socks5-tunnel ends a silent TCP connection and UDP flow. */
    fun tunnelIdleTimeouts(): Pair<Int, Int> {
        val setting = MmkvManager.decodeSettingsString(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT) ?: AppConfig.HEVTUN_RW_TIMEOUT
        val parts = setting.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return tunnelTcpTimeout(parts.getOrNull(0)?.toIntOrNull() ?: 300) to (parts.getOrNull(1)?.toIntOrNull() ?: 60)
    }

    /** Names a server by what mux support depends on, so that a subscription update keeps the choice. */
    internal fun muxKey(outbound: OutboundBean): String =
        listOf(
            outbound.protocol,
            outbound.streamSettings?.network,
            outbound.getServerAddress(),
            outbound.getServerPort(),
            outbound.streamSettings?.wsSettings?.host,
        ).joinToString("|")

    fun isMuxServer(outbound: OutboundBean): Boolean =
        MmkvManager.decodeSettingsStringSet(AppConfig.PREF_MUX_SERVERS)?.contains(muxKey(outbound)) == true

    fun setMuxServer(key: String, enabled: Boolean) {
        val servers = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_MUX_SERVERS) ?: mutableSetOf()
        if (if (enabled) servers.add(key) else servers.remove(key)) {
            MmkvManager.encodeSettings(AppConfig.PREF_MUX_SERVERS, servers)
        }
    }
}
