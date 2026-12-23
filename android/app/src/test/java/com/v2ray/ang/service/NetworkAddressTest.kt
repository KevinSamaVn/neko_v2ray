package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress

class NetworkAddressTest {
    private fun stable(vararg ips: String) = stableAddresses(ips.map(InetAddress::getByName))

    @Test
    fun `a rotated ipv6 suffix or a late ipv4 address is no new network`() {
        val v6 = stable("fe80::1", "2001:db8:1:2::3")
        assertEquals(v6, stable("2001:db8:1:2:aaaa::9"))
        assertFalse(addressesReplaced(v6, stable("2001:db8:1:2::3", "10.1.2.3")))
        assertFalse(addressesReplaced(emptySet(), v6))
        assertTrue(stable("192.0.0.4", "fe80::1").isEmpty())
    }

    @Test
    fun `a new ipv4 address or prefix is`() {
        assertTrue(addressesReplaced(stable("10.1.2.3"), stable("10.9.9.9")))
        assertTrue(addressesReplaced(stable("10.1.2.3", "2001:db8:1:2::3"), stable("10.9.9.9", "2001:db8:1:2::3")))
        assertTrue(addressesReplaced(stable("2001:db8:1:2::3"), stable("2001:db8:9:9::3")))
    }
}
