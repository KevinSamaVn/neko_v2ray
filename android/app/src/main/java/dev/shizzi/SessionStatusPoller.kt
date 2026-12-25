package dev.shizzi

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SessionStatusPoller(
    private val scope: CoroutineScope,
    private val controller: TetherClient,
) {

    private var job: Job? = null

    fun follow(isConnected: () -> Boolean, onStatus: (Result<String>) -> Unit) {
        stop()
        if (!isConnected()) return

        job = scope.launch {
            while (isConnected()) {
                pause()
                if (!isConnected()) return@launch

                val outcome = runCatching { controller.status() }
                if (outcome.isSuccess) onStatus(outcome)
            }
        }
    }

    private suspend fun pause() {
        if (isWatched.value) return delay(WATCHED_MS)
        // Opening the screen ends the long pause.
        withTimeoutOrNull(UNWATCHED_MS) { isWatched.first { it } }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {

        /** True while the hotspot screen is open. Nobody else needs numbers every second. */
        val isWatched = MutableStateFlow(false)

        internal const val WATCHED_MS = 1_000L
        internal const val UNWATCHED_MS = 10_000L
    }
}
