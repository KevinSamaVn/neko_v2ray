package dev.shizzi

import com.v2ray.ang.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SessionErrorTest {
    @Test
    fun `problems get their own explanation`() {
        val missing = "NoSuchMethodException: android.net.TetheringManager.setPreferTestNetworks [boolean]"
        assertEquals(R.string.hotspot_error_android_too_old, SessionError.describe(missing))
        assertEquals(R.string.hotspot_error_vpn_lost, SessionError.describe(SessionError.VPN_LOST + SessionError.TEARDOWN_INCOMPLETE + "x"))
        assertEquals(R.string.hotspot_error_vpn_required, SessionError.describe("IllegalStateException: " + SessionError.VPN_REQUIRED))
        assertEquals(R.string.hotspot_error_generic, SessionError.describe("something else"))
    }
}
