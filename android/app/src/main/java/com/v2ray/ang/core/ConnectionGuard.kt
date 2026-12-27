package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Notices that the tunnel looks connected but carries nothing, and has the core started afresh.
 *
 * It only sends a request of its own when apps send and nothing comes back, or after the phone
 * was asleep, so a working or an idle connection costs neither data nor battery.
 */
class ConnectionGuard(
    private val scope: CoroutineScope,
    private val source: Source,
    private val clock: () -> Long,
) {
    interface Source {
        /** Growing counter of packets or bytes the apps sent. */
        fun sent(): Long

        /** Growing counter of bytes that came from servers. */
        fun received(): Long

        /** False while the phone itself has no network. */
        fun online(): Boolean
        fun running(): Boolean

        /** True while the core is being restarted for another reason. */
        fun busy(): Boolean

        /** Asks a server for an answer through the tunnel. */
        fun answers(): Boolean
        fun onTrouble()
        fun onHealthy()
        fun recover()
    }

    companion object {
        private const val POLL_MS = 3_000L
        private const val POLL_SCREEN_OFF_MS = 20_000L
    }

    private val detector = StallDetector()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    @Volatile
    private var screenOn = true

    fun start() {
        if (job != null) return
        job = scope.launch {
            while (true) {
                val woken = withTimeoutOrNull(if (screenOn || detector.inTrouble) POLL_MS else POLL_SCREEN_OFF_MS) { wake.receive() } != null
                try {
                    check(woken)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "ConnectionGuard: check failed", e)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun onScreen(on: Boolean) {
        screenOn = on
        if (on) wake.trySend(Unit)
    }

    internal fun check(woken: Boolean) {
        val now = clock()
        if (source.busy()) return
        if (!source.online()) {
            // Nothing to repair: the network monitor acts as soon as a network is back.
            detector.reset(now)
            return
        }
        val suspicious = !source.running() || detector.observe(now, source.sent(), source.received(), woken)
        if (!suspicious) return
        // A second try, so that one lost packet does not cut every connection of every app.
        if (source.running()) {
            val before = source.received()
            if (source.answers() || source.answers()) {
                if (detector.healthy(clock())) source.onHealthy()
                return
            }
            // Slow, not dead: other connections got data meanwhile, and a restart would cut them.
            if (!detector.inTrouble && source.received() != before) return
        }
        if (!source.online() || source.busy()) return
        val first = !detector.inTrouble
        if (!detector.mayRecover(clock())) return
        if (first) source.onTrouble()
        source.recover()
    }
}

/** Decides when silence is suspicious and how often a repair may be tried. Times are in milliseconds. */
internal class StallDetector {
    companion object {
        const val SILENCE_MS = 6_000L
        const val MIN_SENT = 4L

        /** Sending without an answer can be normal (a game server is down): then ask rarely. */
        const val QUIET_AFTER_HEALTHY_MS = 60_000L
        const val WAKE_SILENCE_MS = 60_000L
        val RECOVER_GAPS_MS = longArrayOf(0, 8_000, 15_000, 30_000, 60_000, 120_000)
    }

    var inTrouble = false
        private set
    private var received = -1L
    private var sentAtAnswer = 0L
    private var answeredAt = 0L
    private var quietUntil = 0L
    private var recoveries = 0
    private var nextRecovery = 0L

    fun reset(now: Long) {
        received = -1
        answeredAt = now
        quietUntil = 0
    }

    /** True when it is time to ask whether the tunnel still works. */
    fun observe(now: Long, sent: Long, receivedNow: Long, woken: Boolean): Boolean {
        val silentFor = now - answeredAt
        // Counters start again from zero with a new tunnel.
        if (received < 0 || receivedNow != received || sent < sentAtAnswer) {
            val first = received < 0
            received = receivedNow
            sentAtAnswer = sent
            answeredAt = now
            // While in trouble only a real answer counts: a handshake alone also moves bytes.
            return inTrouble && !first
        }
        if (inTrouble) return true
        if (woken && silentFor >= WAKE_SILENCE_MS && now >= quietUntil) return true
        return silentFor >= SILENCE_MS && sent - sentAtAnswer >= MIN_SENT && now >= quietUntil
    }

    /** Returns true when this ends a period of trouble. */
    fun healthy(now: Long): Boolean {
        val ended = inTrouble
        inTrouble = false
        recoveries = 0
        nextRecovery = 0
        answeredAt = now
        quietUntil = now + QUIET_AFTER_HEALTHY_MS
        return ended
    }

    fun mayRecover(now: Long): Boolean {
        inTrouble = true
        if (now < nextRecovery) return false
        recoveries++
        nextRecovery = now + RECOVER_GAPS_MS[recoveries.coerceAtMost(RECOVER_GAPS_MS.lastIndex)]
        return true
    }
}
