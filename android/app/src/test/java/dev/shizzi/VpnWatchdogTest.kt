package dev.shizzi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class VpnWatchdogTest {
    private var now = 0L
    private var vpn = 7L
    private val dog = VpnWatchdog({ vpn }, { now }, {}) {}

    @Test
    fun `a VPN that comes back in time is taken over`() {
        dog.adoptCurrentVpn()
        assertNull(dog.evaluate())
        vpn = 0
        assertNull(dog.evaluate())
        assertEquals(VpnWatchdog.POLL_MISSING_MS, dog.pause())
        now += VpnWatchdog.GRACE_MS - 1
        assertNull(dog.evaluate())
        vpn = 8
        assertEquals(VpnBinding.Adopted(8), dog.evaluate())
        assertEquals(VpnWatchdog.POLL_INTERVAL_MS, dog.pause())
        vpn = 0
        now += VpnWatchdog.GRACE_MS
        assertNull(dog.evaluate())
    }

    @Test
    fun `a VPN that stays away ends sharing`() {
        dog.adoptCurrentVpn()
        vpn = 0
        dog.evaluate()
        now += VpnWatchdog.GRACE_MS
        assertEquals(VpnBinding.Lost(SessionError.VPN_LOST), dog.evaluate())
    }

    @Test
    fun `restarts are spread out and end`() {
        val recovery = SessionRecovery()
        val first = recovery.next(RecoveryEvent.HelperLost(0, true, emptySet()))
        val more = (1..6).map { recovery.next(RecoveryEvent.RestartFailed(it * 1000L, true)) }
        assertEquals(RecoveryAction.Restart(2_000), first)
        assertEquals(RecoveryAction.Restart(60_000), more[4])
        assertEquals(RecoveryAction.End(SessionEnd.RESTART_FAILED, emptySet()), more[5])
    }
}
