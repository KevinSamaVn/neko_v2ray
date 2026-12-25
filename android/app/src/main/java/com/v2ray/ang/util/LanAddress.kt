package com.v2ray.ang.util

import java.net.Inet4Address
import java.net.NetworkInterface

/** Where other devices of the same network find this phone. */
object LanAddress {
    enum class Way { Wifi, Hotspot, Usb, Bluetooth, Other }

    data class Place(val way: Way, val address: String)

    fun all(): List<Place> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }.flatMap { net ->
            net.inetAddresses.toList().filterIsInstance<Inet4Address>()
                .mapNotNull { place(net.name, it.hostAddress.orEmpty(), it.isSiteLocalAddress) }
        }.distinct().sortedBy { it.way }
    }.getOrDefault(emptyList())

    /** Null for what no neighbour can reach: the VPN itself and the mobile network. */
    internal fun place(name: String, address: String, isPrivate: Boolean): Place? {
        if (!isPrivate || UNREACHABLE.any(name::startsWith)) return null
        val way = when {
            // Vendors name the hotspot differently; Android itself starts at these addresses.
            HOTSPOT.any(name::startsWith) || address.startsWith("192.168.43.") -> Way.Hotspot
            name.startsWith("wlan") || name.startsWith("wifi") -> Way.Wifi
            USB.any(name::startsWith) -> Way.Usb
            name.startsWith("bt") -> Way.Bluetooth
            else -> Way.Other
        }
        return Place(way, address)
    }

    private val UNREACHABLE = listOf("tun", "utun", "ppp", "rmnet", "ccmni", "pdp", "v4-", "clat", "dummy", "testtun", "ipsec", "seth_")
    private val HOTSPOT = listOf("ap", "swlan", "softap", "wlan1", "wlan2", "wigig")
    private val USB = listOf("rndis", "usb", "ncm")
}
