package dev.shizzi

import java.util.concurrent.atomic.AtomicBoolean

sealed interface VpnBinding {

    data class Adopted(val handle: Long) : VpnBinding

    data class Lost(val problem: String) : VpnBinding
}

fun interface VpnLocator {

    fun currentVpnHandle(): Long
}

class VpnWatchdog(
    private val locator: VpnLocator,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = SessionLog::info,
    private val onChange: (VpnBinding) -> Unit,
) {

    private val isRunning = AtomicBoolean(false)
    private var thread: Thread? = null

    private var boundHandle = UNBOUND

    private var missingSince: Long? = null

    fun adoptCurrentVpn(): Long {
        boundHandle = locator.currentVpnHandle()
        return boundHandle
    }

    fun start() {
        if (!isRunning.compareAndSet(false, true)) return

        thread = Thread({ monitor() }, "vpn-watchdog").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        isRunning.set(false)

        val watcher = thread
        thread = null
        if (watcher != null && watcher != Thread.currentThread()) watcher.interrupt()
    }

    private fun monitor() {
        while (isRunning.get()) {
            val didSleep = runCatching { Thread.sleep(pause()) }.isSuccess
            if (!didSleep || !isRunning.get()) return

            val binding = evaluate() ?: continue
            if (binding is VpnBinding.Lost) isRunning.set(false)

            onChange(binding)
            if (binding is VpnBinding.Lost) return
        }
    }

    internal fun evaluate(): VpnBinding? {
        val observed = locator.currentVpnHandle()

        if (observed != UNBOUND) return adopt(observed)

        if (boundHandle == UNBOUND) return null

        val now = clock()
        val since = missingSince ?: now.also {
            missingSince = it
            log("no VPN present, session is bound to $boundHandle; waiting for the VPN to return")
        }
        return if (now - since < GRACE_MS) null else VpnBinding.Lost(SessionError.VPN_LOST)
    }

    private fun adopt(observed: Long): VpnBinding? {
        missingSince = null
        if (observed == boundHandle) return null

        val previous = boundHandle
        boundHandle = observed
        log(adoptionMessage(previous, observed))
        return VpnBinding.Adopted(observed)
    }

    internal fun pause(): Long = if (missingSince == null) POLL_INTERVAL_MS else POLL_MISSING_MS

    private fun adoptionMessage(previous: Long, adopted: Long): String = when (previous) {
        UNBOUND -> "vpn adopted: pinning the datapath to handle $adopted"
        else -> "vpn replaced: handle $previous is gone, re-pinning to $adopted"
    }

    internal companion object {
        const val UNBOUND = 0L

        /** Short, because the clients have no internet from a VPN change until it is noticed. */
        const val POLL_INTERVAL_MS = 2_000L
        const val POLL_MISSING_MS = 1_000L

        /**
         * Changing servers or networks takes the VPN away for a while. Nothing leaks meanwhile: the
         * sockets stay bound to the network that is gone, so they fail instead of going around it.
         */
        const val GRACE_MS = 90_000L
    }
}
