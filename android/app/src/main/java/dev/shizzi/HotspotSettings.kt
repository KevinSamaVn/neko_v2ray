package dev.shizzi

import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager

/** What the hotspot screen lets the user choose, kept with the app's other settings. */
data class HotspotSettings(
    val isLogging: Boolean,
    val vpnMode: VpnMode,
    val customDns: String,
    val sharing: SharingSetup,
) {
    companion object {
        fun load() = HotspotSettings(
            isLogging = true,
            // Requiring the VPN keeps the clients from going out unprotected without anyone noticing.
            vpnMode = if (MmkvManager.decodeSettingsBool(AppConfig.PREF_HOTSPOT_REQUIRE_VPN, true)) VpnMode.ALWAYS else VpnMode.AUTO,
            customDns = "",
            sharing = SharingSetup(
                wired = if (MmkvManager.decodeSettingsBool(AppConfig.PREF_HOTSPOT_WIRED, false)) WiredTethering.AUTO else WiredTethering.OFF,
                isWifiHotspotChosen = true,
            ),
        )
    }
}
