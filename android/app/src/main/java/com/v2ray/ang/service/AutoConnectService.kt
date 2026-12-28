package com.v2ray.ang.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.enums.NotificationChannelType
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.receiver.AutoConnectReceiver
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs for a short while after the phone changed between Wi-Fi and mobile data: on mobile data it tests every
 * server, picks the fastest and connects; on Wi-Fi it disconnects.
 *
 * Android keeps the old network for half a minute after a change and names it as if it were in use. This service
 * watches for itself until that is over, so that a change back is noticed at once.
 */
class AutoConnectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watching: Job? = null
    private var hiding: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun attachBaseContext(newBase: Context?) = super.attachBaseContext(newBase?.let(AppLocaleManager::localizedContext))

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants the notification at once, whatever happens next.
        if (intent?.getBooleanExtra(EXTRA_WIFI, false) == true) show(Link.WIFI, R.string.auto_on_wifi) else show(Link.MOBILE, R.string.auto_on_mobile)
        if (watching == null) watching = scope.launch { watch() }
        return START_NOT_STICKY
    }

    enum class Link { WIFI, MOBILE, NONE }

    @OptIn(FlowPreview::class)
    private suspend fun watch() {
        links().debounce(SETTLE_MS).distinctUntilChanged().collectLatest { link ->
            LogUtil.i(AppConfig.TAG, "AutoConnect: now on $link")
            when (link) {
                Link.WIFI -> disconnect()
                Link.MOBILE -> connect()
                Link.NONE -> Unit
            }
            delay(WATCH_MS)
            AutoConnectReceiver.arm(applicationContext)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun disconnect() {
        if (!CoreServiceManager.isOn()) return
        show(Link.WIFI, R.string.auto_on_wifi)
        LauncherManager.stopService(this)
    }

    private suspend fun connect() {
        if (CoreServiceManager.isOn() || !AutoConnectReceiver.canConnect(this)) return
        show(Link.MOBILE, R.string.auto_on_mobile)
        val fastest = findFastest()
        // The user may have connected by hand meanwhile.
        if (CoreServiceManager.isOn()) return
        val guid = fastest?.first ?: MmkvManager.getSelectServer()?.takeUnless { CoreConfigManager.needsTerms(this, it) } ?: return
        LauncherManager.startService(this, guid)
        val name = MmkvManager.decodeServerConfig(guid)?.remarks.orEmpty()
        NotificationHelper.updateNotification(
            NotificationChannelType.AUTO_CONNECT, this, getString(R.string.auto_title),
            if (fastest != null) getString(R.string.auto_connected, name, fastest.second) else getString(R.string.auto_connected_blind, name)
        )
    }

    /** Tests all servers by HTTP. Null when none answered in time: a mobile network may need the VPN to carry anything. */
    private suspend fun findFastest(): Pair<String, Long>? {
        val selected = MmkvManager.getSelectServer()
        val guids = MmkvManager.decodeAllServerList().distinct().filterNot { CoreConfigManager.needsTerms(this, it) }.sortedByDescending { it == selected }
        if (guids.isEmpty()) return null
        val answers = HashMap<String, Long>()
        val request = Utils.getUuid()
        val events = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) == request) events.trySend(intent)
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY), Utils.receiverFlags())
        try {
            // In a process of its own, which may break without taking the VPN along.
            MessageHelper.sendMsg2TestService(this, TestServiceMessage(AppConfig.MSG_MEASURE_CONFIG_START, serverGuids = guids), request)
            withTimeoutOrNull(TEST_MS) {
                while (true) {
                    // Those that are still silent after the others have answered are not the fastest.
                    val event = if (answers.isEmpty()) events.receive() else withTimeoutOrNull(QUIET_MS) { events.receive() } ?: break
                    when (event.getIntExtra("key", 0)) {
                        AppConfig.MSG_MEASURE_CONFIG_SUCCESS ->
                            event.serializable<RealPingResult>("content")?.takeIf { it.delayMillis >= 0 }?.let { answers[it.guid] = it.delayMillis }
                        AppConfig.MSG_MEASURE_CONFIG_FINISH, AppConfig.MSG_MEASURE_CONFIG_CANCEL -> break
                    }
                }
            }
        } finally {
            unregisterReceiver(receiver)
            MessageHelper.sendMsg2TestService(this, TestServiceMessage(AppConfig.MSG_MEASURE_CONFIG_CANCEL))
        }
        LogUtil.i(AppConfig.TAG, "AutoConnect: ${answers.size} of ${guids.size} servers answered")
        return answers.minByOrNull { it.value }?.toPair()
    }

    /**
     * What the phone is on. Asked again and again: Android tells of a lost network while it still names it, and says
     * nothing more afterwards. This lasts no longer than the watch.
     */
    private fun links() = flow {
        while (true) {
            emit(AutoConnectReceiver.link(this@AutoConnectService))
            delay(LOOK_EVERY_MS)
        }
    }.distinctUntilChanged()

    /** The notification leaves before the watch is over. Without it Android still leaves the service alone for a minute. */
    private fun show(link: Link, text: Int) {
        val (channel, other) = if (link == Link.WIFI) NotificationChannelType.AUTO_DISCONNECT to NotificationChannelType.AUTO_CONNECT
        else NotificationChannelType.AUTO_CONNECT to NotificationChannelType.AUTO_DISCONNECT
        try {
            NotificationHelper.startForeground(this, channel, getString(R.string.auto_title), getString(text))
        } catch (e: IllegalStateException) {
            // Android 12 and later may refuse this to a service that has left the foreground. The VPN lives in this process.
            LogUtil.w(AppConfig.TAG, "AutoConnect: not in the foreground", e)
            NotificationHelper.notify(channel, this, getString(R.string.auto_title), getString(text))
        }
        NotificationHelper.cancel(other, this)
        hiding?.cancel()
        hiding = scope.launch {
            delay(NotificationHelper.NEWS_MS)
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** What the phone has changed to. Asked right after a change, Android may name neither. */
        const val EXTRA_WIFI = "wifi"

        /** A network that changes is often gone and back within a moment. */
        private const val SETTLE_MS = 700L
        private const val LOOK_EVERY_MS = 400L

        /** A little longer than Android keeps the old network. */
        private const val WATCH_MS = 40_000L
        private const val TEST_MS = 12_000L
        private const val QUIET_MS = 2_000L
    }
}
