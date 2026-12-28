package com.v2ray.ang.core

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.LogBook
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.service.TProxyService
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.lang.ref.SoftReference
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

object CoreServiceManager {
    private const val STOP_WAIT_MS = 4_000L
    private const val RELOAD_ATTEMPTS = 3
    private const val RELOAD_RETRY_MS = 1_000L
    private const val PROBE_TIMEOUT_MS = 5_000L

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    private var currentConfig: ProfileItem? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null
    private var networkMonitor: NetworkMonitor? = null
    private val connectionTestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val isReloading = AtomicBoolean(false)

    @Volatile
    private var reloadAgain = false

    /** True from start to stop, also while the core itself is down for a reload. */
    @Volatile
    private var wanted = false

    /** Server the tunnel was started with; picking another one in the list must wait for a restart. */
    private var currentGuid: String? = null
    private var stopJob: Job? = null

    /** Held while the core is started or stopped, so that a reload and a stop cannot overlap. */
    private val coreLock = ReentrantLock()

    /** Counts the starts: a reload that began before a stop must not touch the tunnel after it. */
    @Volatile
    private var session = 0
    private var guard: ConnectionGuard? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val traffic = TrafficTotals()

    @Volatile
    private var troubled = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    private var currentVpnInterface: ParcelFileDescriptor? = null

    /** When the user connected, on the clock of [SystemClock.elapsedRealtime]. A reload does not change it. */
    @Volatile
    var connectedAt = 0L
        private set

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            field = value
            val service = value?.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    /** Also while the core is loaded anew, as it is whenever the network changes. */
    fun isOn() = wanted || isRunning()

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        // A restart starts again before the old core is gone. It must wait, not fail and switch off.
        stopJob?.let { stopping -> runBlocking { withTimeoutOrNull(STOP_WAIT_MS) { stopping.join() } } }
        stopJob = null
        if (isRunning()) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running")
            return false
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }
        LogBook.begin(service)

        try {
            doStartCoreLoop(service, vpnInterface)
            return true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            wanted = false
            serviceScope.launch { LogBook.collect(service, now = true) }
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            NotificationManager.cancelNotification()
            return false
        }
    }

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?) {
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())

        currentVpnInterface = vpnInterface
        wanted = true
        troubled = false
        session++
        connectedAt = SystemClock.elapsedRealtime()
        val prepared = prepareCore(service, MmkvManager.getSelectServer() ?: error("No server selected"))
        coreLock.withLock { launchCore(service, vpnInterface, prepared) }
        startNetworkMonitor(service)
        startGuard(service)
    }

    private class Prepared(val guid: String, val config: ProfileItem, val content: String)

    /** Everything that can fail or take long, resolving the server's name included. */
    @Throws(Exception::class)
    private fun prepareCore(service: Service, guid: String): Prepared {
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        if (!result.status) {
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }
        return Prepared(guid, config, result.content)
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, prepared: Prepared, isReload: Boolean = false) {
        val config = prepared.config
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")

        currentGuid = prepared.guid
        currentConfig = config
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        coreController.startLoop(prepared.content, tunFd)

        if (!isRunning()) {
            error("Core failed to start")
        }

        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService()
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        if (!isReload) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, "")
        }
        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
        // Reading the configuration and the lists of domains leaves a lot behind.
        releaseMemory(5_000)
    }

    private var memoryReleasedAt = 0L

    private fun releaseMemory(afterMs: Long) {
        val now = SystemClock.elapsedRealtime()
        // The screen goes on and off many times an hour.
        if (afterMs == 0L && now - memoryReleasedAt < 10 * 60_000L) return
        memoryReleasedAt = now
        serviceScope.launch {
            kotlinx.coroutines.delay(afterMs)
            CoreNativeManager.releaseMemory()
        }
    }

    /**
     * Stops the V2Ray core service.
     * Unregisters broadcast receivers, stops notifications, and shuts down plugins.
     * @return True if the core was stopped successfully, false otherwise.
     */
    fun stopCoreLoop(): Boolean {
        wanted = false
        guard?.stop()
        guard = null
        connectionTestScope.coroutineContext.cancelChildren()
        val service = getService() ?: return false

        networkMonitor?.unregister()
        networkMonitor = null
        currentVpnInterface = null

        // Also when no core runs right now: a reload may be about to start one.
        stopJob = serviceScope.launch {
            try {
                coreLock.withLock { if (!wanted) coreController.stopLoop() }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
            }
            LogBook.collect(service)
        }

        // Close existing browser dialer
        CoreNativeManager.reconcileBrowserDialer("")
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }

        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
        NotificationManager.cancelNotification()

        try {
            service.unregisterReceiver(mMsgReceive)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to unregister receiver", e)
        }

        return true
    }

    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    private fun startNetworkMonitor(service: Service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkMonitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks -> serviceControl?.get()?.setUnderlyingNetworks(networks) },
            onHandover = { reloadCore() },
        ).also { it.register() }
    }

    private fun startGuard(service: Service) {
        if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_RECOVER, AppConfig.DEFAULT_AUTO_RECOVER)) return
        guard?.stop()
        guard = ConnectionGuard(serviceScope, GuardSource(service), SystemClock::elapsedRealtime).also { it.start() }
    }

    private class GuardSource(private val service: Service) : ConnectionGuard.Source {
        private val viaTunnel = currentVpnInterface != null && SettingsManager.isUsingHevTun()

        override fun sent(): Long = (if (viaTunnel) TProxyService.sentPackets() else null) ?: traffic.refresh().uplink

        override fun received(): Long = traffic.refresh().downlink

        override fun online(): Boolean = networkMonitor?.isOnline ?: true

        override fun running(): Boolean = CoreServiceManager.isRunning()

        override fun busy(): Boolean = isReloading.get()

        override fun answers(): Boolean = try {
            coreController.reachable(
                "${SettingsManager.getDelayTestUrl()} ${SettingsManager.getDelayTestUrl(true)}",
                PROBE_TIMEOUT_MS,
            )
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Probe failed", e)
            false
        }

        override fun onTrouble() {
            troubled = true
            serviceScope.launch { LogBook.collect(service) }
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_RECONNECTING, "")
            NotificationManager.showReconnecting()
        }

        override fun onHealthy() {
            troubled = false
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_RECONNECTED, "")
            NotificationManager.showReconnected()
        }

        override fun recover() {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: No answer through the tunnel, starting the core again")
            // A mobile network may reach one address of the server and lose another.
            CoreConfigManager.serverTurn++
            reloadCore()
        }
    }

    /**
     * Restarts the core in place after the upstream network changed or the tunnel went silent: the
     * service, the notification and the VPN interface all stay up, so nothing of this is visible.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one. That happens
     * before the old core stops, so a slow or failing name server costs no working connection.
     *
     * A request that arrives during a reload makes it run once more: the network has changed again.
     *
     * @return True if the core is running again.
     */
    private fun reloadCore(): Boolean {
        reloadAgain = true
        var running = false
        while (reloadAgain && isReloading.compareAndSet(false, true)) {
            try {
                reloadAgain = false
                running = reloadOnce()
            } finally {
                isReloading.set(false)
            }
        }
        return running
    }

    private fun reloadOnce(): Boolean {
        val service = getService() ?: return false
        val mine = session
        fun current() = wanted && session == mine
        var message = ""
        for (attempt in 0 until RELOAD_ATTEMPTS) {
            if (!current()) return false
            if (attempt > 0) Thread.sleep(RELOAD_RETRY_MS)
            try {
                val guid = currentGuid?.takeIf { MmkvManager.decodeServerConfig(it) != null }
                    ?: MmkvManager.getSelectServer() ?: error("No server selected")
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload start...")
                val prepared = prepareCore(service, guid)
                coreLock.withLock {
                    if (!current()) return false
                    connectionTestScope.coroutineContext.cancelChildren()
                    coreController.stopLoop()
                    launchCore(service, currentVpnInterface, prepared, isReload = true)
                }
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload finished")
                return true
            } catch (e: Exception) {
                message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to reload core: $message", e)
                // The old core is still working and will do until the next try.
                if (isRunning()) return false
            }
        }
        if (guard == null && current()) {
            // Nobody would try again, and a tunnel without a core only blocks the phone's traffic.
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            Handler(Looper.getMainLooper()).post { serviceControl?.get()?.stopService() }
        }
        return false
    }

    /** Growing totals per outbound. Reading the core resets its counters, so all readers share this. */
    fun trafficTotals(): TrafficTotals.Snapshot = traffic.refresh()

    class TrafficTotals {
        class Snapshot(val byOutbound: Map<Pair<String, String>, Long>) {
            val uplink = byOutbound.entries.sumOf { (key, value) -> if (key.isProxied(AppConfig.UPLINK)) value else 0L }
            val downlink = byOutbound.entries.sumOf { (key, value) -> if (key.isProxied(AppConfig.DOWNLINK)) value else 0L }

            private fun Pair<String, String>.isProxied(direction: String) =
                second == direction && first != AppConfig.TAG_BLOCKED && first != AppConfig.TAG_DIRECT
        }

        private val totals = HashMap<Pair<String, String>, Long>()

        @Synchronized
        fun refresh(read: () -> List<OutboundTrafficStat> = ::queryAllOutboundTrafficStats): Snapshot {
            read().forEach { totals.merge(it.tag to it.direction, it.value, Long::plus) }
            return Snapshot(HashMap(totals))
        }
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    private fun queryAllOutboundTrafficStats(): List<OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        if (!isRunning()) return emptyList()

        val payload = coreController.queryAllOutboundTrafficStats()

        val result = ArrayList<OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
//        LogUtil.d(AppConfig.TAG, "Queried outbound traffic stats: $result")
        return result
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String) {
        val service = getService() ?: return
        if (!isRunning() || isReloading.get()) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            return
        }

        connectionTestScope.coroutineContext.cancelChildren()
        connectionTestScope.launch {
            var time = -1L
            var errorStr = ""

            try {
                time = coreController.measureDelay(SettingsManager.getDelayTestUrl())
            } catch (e: Exception) {
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Failed to measure delay, trying the other address", e)
                errorStr = e.message?.substringAfter("\":").orEmpty()
            }
            if (time == -1L) {
                ensureActive()
                try {
                    time = coreController.measureDelay(SettingsManager.getDelayTestUrl(true))
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":").orEmpty()
                }
            }

            ensureActive()
            val initialResult = ConnectionTestResult(
                delayMillis = time,
                errorMessage = errorStr,
                country = null,
                ipAddress = null,
            )
            withContext(Dispatchers.Main.immediate) {
                if (isRunning()) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, initialResult, requestId)
                } else {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                    return@withContext
                }
            }

            if (time >= 0) {
                val endpoint = SpeedtestManager.getRemoteIPInfo()
                if (endpoint != null && (endpoint.country != null || endpoint.ipAddress != null)) {
                    ensureActive()
                    val fullResult = ConnectionTestResult(
                        delayMillis = time,
                        errorMessage = errorStr,
                        country = endpoint.country,
                        ipAddress = endpoint.ipAddress,
                    )
                    withContext(Dispatchers.Main.immediate) {
                        if (isRunning()) {
                            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, fullResult, requestId)
                        }
                    }
                }
            }
        }.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            }
        }
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback startup")
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback shutdown")
            return 0
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback onEmitStatus $s")
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")
                //LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid,${PackageUidResolver.uidToPackageName(uid.toString())}")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_REGISTER_CLIENT -> {
                    if (isOn()) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")
                        if (troubled) MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RECONNECTING, "")
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    serviceControl.stopService()
                }

                AppConfig.MSG_STATE_RESTART -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    // The UI and daemon run in separate processes, so acknowledge the active
                    // daemon before stopping it instead of relying on possibly stale UI state.
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK

                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.Default).launch {
                        try {
                            serviceControl.stopService()
                            delay(500L)
                            LauncherManager.startService(serviceControl.getService())
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }

                AppConfig.MSG_QUERY_TRAFFIC -> {
                    val service = serviceControl.getService()
                    serviceScope.launch {
                        val totals = trafficTotals()
                        val answer = longArrayOf(SystemClock.elapsedRealtime(), totals.uplink, totals.downlink, connectedAt)
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_TRAFFIC, answer)
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    NotificationManager.stopSpeedNotification()
                    guard?.onScreen(false)
                    releaseMemory(0)
                    serviceScope.launch { LogBook.collect(serviceControl.getService()) }
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                    guard?.onScreen(true)
                }
            }
        }
    }
}
