package com.v2ray.ang.util

import com.v2ray.ang.util.LanAddress.Way
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LanAddressTest {
    @Test
    fun `only what a neighbour can reach`() {
        fun way(name: String, address: String, isPrivate: Boolean = true) = LanAddress.place(name, address, isPrivate)?.way
        assertEquals(Way.Wifi, way("wlan0", "192.168.1.5"))
        assertEquals(Way.Hotspot, way("wlan0", "192.168.43.1"))
        assertEquals(Way.Hotspot, way("ap0", "10.71.3.90"))
        assertEquals(Way.Usb, way("rndis0", "192.168.42.129"))
        assertEquals(null, way("tun0", "10.10.14.1"))
        assertEquals(null, way("rmnet_data1", "10.120.3.4"))
        assertEquals(null, way("wlan0", "8.8.8.8", isPrivate = false))
    }
}
