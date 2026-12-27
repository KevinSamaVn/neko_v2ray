package com.v2ray.ang.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectionGuardTest {
    private class Phone : ConnectionGuard.Source {
        var now = 0L
        var sent = 0L
        var received = 0L
        var online = true
        var running = true
        var busy = false
        var works = true
        var repairs = false
        var probes = 0
        var receivedByProbe = 0L
        val recoveredAt = mutableListOf<Long>()
        val events = mutableListOf<String>()

        override fun sent() = sent
        override fun received() = received
        override fun online() = online
        override fun running() = running
        override fun busy() = busy
        override fun answers(): Boolean { probes++; received += receivedByProbe; return works }
        override fun onTrouble() { events += "trouble" }
        override fun onHealthy() { events += "healthy" }
        override fun recover() {
            recoveredAt += now
            if (repairs) { works = true; running = true }
        }

        val guard = ConnectionGuard(CoroutineScope(Dispatchers.Unconfined), this) { now }

        fun run(seconds: Int, sending: Long = 0, receiving: Long = 0) = repeat(seconds / 3) {
            now += 3_000
            sent += sending
            received += receiving
            guard.check(woken = false)
        }
    }

    @Test
    fun `a working or an idle tunnel is never asked`() {
        val phone = Phone()
        phone.run(300, sending = 10, receiving = 1000)
        phone.run(3600)
        assertEquals(0, phone.probes)
        assertTrue(phone.recoveredAt.isEmpty())
    }

    @Test
    fun `a dead tunnel is repaired once within 15 seconds and reported`() {
        val phone = Phone().apply { run(60, sending = 10, receiving = 1000); works = false; repairs = true }
        val from = phone.now
        phone.run(60, sending = 10)
        assertEquals(1, phone.recoveredAt.size)
        assertTrue(phone.recoveredAt.single() - from <= 15_000)
        assertEquals(listOf("trouble", "healthy"), phone.events)
    }

    @Test
    fun `apps sending into the void do not cut the others`() {
        val phone = Phone()
        phone.run(600, sending = 10)
        assertTrue(phone.recoveredAt.isEmpty())
        assertTrue(phone.probes in 5..11, "probes ${phone.probes}")
    }

    @Test
    fun `a server that stays dead is tried less and less often`() {
        val phone = Phone().apply { works = false }
        phone.run(3600, sending = 10)
        assertTrue(phone.recoveredAt.size in 20..40, "tries ${phone.recoveredAt.size}")
        assertTrue(phone.recoveredAt.zipWithNext { a, b -> b - a }.last() >= 120_000)
        assertEquals(listOf("trouble"), phone.events)
    }

    @Test
    fun `without a network or during another restart it waits`() {
        val phone = Phone().apply { works = false; online = false }
        phone.run(120, sending = 10)
        phone.online = true
        phone.busy = true
        phone.run(120, sending = 10)
        assertEquals(0, phone.probes)
        assertTrue(phone.recoveredAt.isEmpty())
    }

    @Test
    fun `a core that is gone is started again without asking`() {
        val phone = Phone().apply { running = false; repairs = true }
        phone.run(3)
        assertEquals(1, phone.recoveredAt.size)
        assertEquals(0, phone.probes)
    }

    @Test
    fun `a slow tunnel that still brings data is not cut`() {
        val phone = Phone().apply { run(60, sending = 10, receiving = 1000); works = false; receivedByProbe = 500 }
        phone.run(120, sending = 10)
        assertTrue(phone.probes > 0)
        assertTrue(phone.recoveredAt.isEmpty())
    }

    @Test
    fun `waking up after a long sleep asks once`() {
        val detector = StallDetector()
        assertFalse(detector.observe(0, 0, 0, woken = false))
        assertFalse(detector.observe(30_000, 0, 0, woken = true))
        assertTrue(detector.observe(600_000, 1, 0, woken = true))
        detector.healthy(600_500)
        assertFalse(detector.observe(610_000, 1, 0, woken = true))
    }

    @Test
    fun `readers of the traffic do not take it from each other`() {
        val totals = CoreServiceManager.TrafficTotals()
        val feed = ArrayDeque(listOf(listOf(stat("proxy", "downlink", 5)), listOf(stat("proxy", "downlink", 7), stat("direct", "downlink", 9))))
        assertEquals(5, totals.refresh { feed.removeFirst() }.downlink)
        val last = totals.refresh { feed.removeFirst() }
        assertEquals(12, last.downlink)
        assertEquals(9L, last.byOutbound["direct" to "downlink"])
    }

    private fun stat(tag: String, direction: String, value: Long) = com.v2ray.ang.dto.OutboundTrafficStat(tag, direction, value)
}
