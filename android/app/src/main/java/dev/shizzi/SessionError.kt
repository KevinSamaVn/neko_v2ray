package dev.shizzi

import androidx.annotation.StringRes
import com.v2ray.ang.R

// Session errors stay in English in SessionUiState.lastError and the log; describe() maps them to
// translated text when they are shown to the user.
object SessionError {

    const val VPN_LOST = "VPN disconnected. Session stopped to keep devices protected."

    const val VPN_REQUIRED = "followVpn: vpn mode always requires an active VPN, none is connected"

    const val DOWNSTREAM_NOT_STARTED = "restartDownstream:"

    const val UPSTREAM_NOT_VERIFIED = "verifyUpstream:"

    const val TEARDOWN_INCOMPLETE = "; teardown incomplete: "

    // The call that sends a hotspot's traffic into the app; tethering modules before Android 13 may lack it.
    private const val MISSING_SYSTEM_PART = "setPreferTestNetworks"

    private const val UPSTREAM_LOST = "upstream "

    private val DOWNSTREAM_LEFT_UP = listOf(
        "downstream did not release",
        "downstream still tethered",
        "dumpsys tethering timed out",
        "could not verify downstream",
    )

    private val known = mapOf(
        VPN_LOST to R.string.hotspot_error_vpn_lost,
        SessionEnd.RESTART_FAILED.message(isHotspotPossiblyOn = false) to R.string.hotspot_error_restart_failed,
        SessionEnd.RESTART_FAILED.message(isHotspotPossiblyOn = true) to R.string.hotspot_error_restart_failed,
        SessionEnd.SHIZUKU_STOPPED.message(isHotspotPossiblyOn = false) to R.string.hotspot_error_shizuku_stopped,
        SessionEnd.SHIZUKU_STOPPED.message(isHotspotPossiblyOn = true) to R.string.hotspot_error_shizuku_stopped,
    )

    @StringRes
    fun describe(raw: String): Int {
        val problem = raw.substringBefore(TEARDOWN_INCOMPLETE)
        return known[problem] ?: when {
            MISSING_SYSTEM_PART in problem -> R.string.hotspot_error_android_too_old
            VPN_REQUIRED in problem -> R.string.hotspot_error_vpn_required
            DOWNSTREAM_NOT_STARTED in problem -> R.string.hotspot_error_not_started
            UPSTREAM_NOT_VERIFIED in problem -> R.string.hotspot_error_not_routed
            problem.startsWith(UPSTREAM_LOST) -> R.string.hotspot_error_not_routed
            DOWNSTREAM_LEFT_UP.any(problem::startsWith) -> R.string.hotspot_maybe_on
            else -> R.string.hotspot_error_generic
        }
    }
}
