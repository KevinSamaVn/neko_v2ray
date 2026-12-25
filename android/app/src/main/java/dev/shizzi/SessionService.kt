package dev.shizzi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.R)
class SessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob())
    private val controller = TetherClient()
    private val notification by lazy { SessionNotification(this) }
    private val statusPoller = SessionStatusPoller(scope, controller)

    private val internalState get() = sessionState

    private var isStopping = false

    private var startJob: Job? = null

    private var generation = 0

    private val sessionLock = Mutex()

    override fun onCreate() {
        super.onCreate()
        controller.onSessionLost = ::handleSessionLost
        liveService = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isStopping = intent?.action == ACTION_STOP
        startForeground(
            NOTIFICATION_ID,
            notification.build(
                SessionUiState(status = UiStatus.LOADING),
                isStopping,
            ),
        )

        when {
            isStopping -> stopSession()
            else -> startSession()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startSession() {
        if (internalState.value.isBusy) {
            return
        }
        val attempt = ++generation
        recovery.cancel()
        internalState.update {
            it.copy(
                isBusy = true,
                status = UiStatus.LOADING,
                lastError = "",
                detail = "",
                isHotspotPossiblyOn = false,
            )
        }

        startJob = scope.launch {

            val settings = HotspotSettings.load()

            val outcome = sessionLock.withLock {
                if (attempt != generation) return@launch
                runCatching {
                    controller.start(settings)
                }
            }
            if (attempt != generation) return@launch

            outcome.exceptionOrNull()?.let { failure ->
                SessionLog.error(
                    "start failed in the app process: " +
                        "${failure.javaClass.name}: ${failure.message}",
                )
            }

            internalState.update { current -> current.applyOutcome(outcome) }
            publishState()
            followStatus()
        }
    }

    private fun followStatus() = statusPoller.follow(
        isConnected = { internalState.value.status == UiStatus.CONNECTED },
        onStatus = { outcome ->
            internalState.update { current -> current.applyOutcome(outcome) }
            publishState()
            keepAwakeForClients()
            when (internalState.value.status) {
                UiStatus.READY -> finishEndedSession()
                UiStatus.ERROR -> recoverFailedSession(internalState.value.lastError)
                else -> Unit
            }
        },
    )

    /** Sharing worked and then failed. Unless the VPN is really off, it is worth another try. */
    private fun recoverFailedSession(problem: String) {
        SessionLog.error("session failed while sharing: $problem")
        if (SessionError.VPN_LOST in problem) return
        recovery.onHelperLost(emptySet())
    }

    /**
     * The traffic of the clients passes through an ordinary process. With the screen off the phone
     * falls asleep between packets, which the clients notice as stutter and lost connections.
     */
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "neko:hotspot")
            .apply { setReferenceCounted(false) }
    }

    private fun keepAwakeForClients() {
        val state = internalState.value
        if (state.status == UiStatus.CONNECTED && state.clientCount > 0) wakeLock.acquire(WAKE_LOCK_MS) else wakeLock.release()
    }

    /** The session stopped on its own, as a stop would; release it the same way. */
    private fun finishEndedSession() {
        val ended = generation

        scope.launch {
            sessionLock.withLock { controller.unbindAndStopDaemon() }
            if (ended == generation) stopSelf()
        }
    }

    private fun stopSession() {
        val stopped = ++generation
        wakeLock.release()

        val abandoned = startJob
        startJob = null

        recovery.cancel()
        statusPoller.stop()

        internalState.update {
            it.asStopped()
        }

        publishState()

        scope.launch {

            abandoned?.cancelAndJoin()

            sessionLock.withLock {
                runCatching { controller.stop() }
                    .onFailure { SessionLog.error("teardown failed: ${it.message}") }

                controller.unbindAndStopDaemon()
            }


            if (stopped == generation) stopSelf()
        }
    }

    private fun handleSessionLost() {
        statusPoller.stop()
        isStopping = false

        SessionLog.error("shell process died")
        recovery.onHelperLost(internalState.value.downstreams)
    }

    private val recoveryHost = object : RecoveryHost {

        override fun showReconnecting() {
            internalState.update { current -> current.asReconnecting() }
            publishState()
        }

        override fun showWaitingForShizuku() {
            internalState.update { current -> current.asWaitingForShizuku() }
            publishState()
        }

        override suspend fun restartSession(): Boolean {
            val settings = HotspotSettings.load()
            val outcome = sessionLock.withLock {
                runCatching {
                    controller.start(settings)
                }
            }
            currentCoroutineContext().ensureActive()

            val restarted = internalState.value.applyOutcome(outcome)
            if (restarted.status != UiStatus.CONNECTED) {
                SessionLog.warn("restart did not come up: ${restarted.lastError}")
                return false
            }

            internalState.update { restarted.copy(isReconnecting = false) }
            publishState()
            followStatus()
            return true
        }

        override suspend fun endSession(end: RecoveryAction.End) {
            val problem = releaseOrphaned(end)
            problem?.let { SessionLog.error("orphan recovery failed: $it") }

            val isHotspotPossiblyOn = problem != null
            internalState.update { current ->
                current.asEnded(end.reason.message(isHotspotPossiblyOn), isHotspotPossiblyOn)
            }
            publishState()

            sessionLock.withLock { controller.unbindAndStopDaemon() }
            stopSelf()
        }
    }

    private val recovery = SessionRecoveryRunner(scope, recoveryHost)

    /** Null once the downstreams the lost helper started are down. */
    private suspend fun releaseOrphaned(end: RecoveryAction.End): String? = when {
        end.orphaned.isEmpty() -> null
        end.reason == SessionEnd.SHIZUKU_STOPPED -> "Shizuku is not running"
        else -> sessionLock.withLock { controller.releaseOrphanedDownstream(end.orphaned) }
    }

    private fun publishState() {
        notificationManager().notify(
            NOTIFICATION_ID,
            notification.build(internalState.value, isStopping),
        )
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    override fun onDestroy() {
        wakeLock.release()
        recovery.cancel()
        controller.onSessionLost = null
        controller.unbind()
        scope.cancel()
        liveService = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 41

        /** Longer than the pause between two looks at the session, which renew it. */
        private const val WAKE_LOCK_MS = 60_000L
        const val ACTION_STOP = "com.v2ray.ang.hotspot.STOP"

        private val sessionState = MutableStateFlow(SessionUiState())

        val liveState: StateFlow<SessionUiState> = sessionState.asStateFlow()

        private var liveService: SessionService? = null

        val isRunning: Boolean get() = liveService != null

        val isSessionUp: Boolean get() = liveState.value.status == UiStatus.CONNECTED

        val isSessionBusy: Boolean get() = liveState.value.status == UiStatus.LOADING

        val isSessionRecovering: Boolean get() = liveState.value.isRecovering

        fun start(context: Context) {
            context.startForegroundService(Intent(context, SessionService::class.java))
        }

        fun stop(context: Context) {
            context.startForegroundService(
                Intent(context, SessionService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
