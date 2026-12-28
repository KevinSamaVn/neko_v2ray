package com.v2ray.ang.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.service.AutoConnectService
import com.v2ray.ang.service.AutoConnectService.Link
import com.v2ray.ang.util.LogUtil
import kotlin.concurrent.thread

/**
 * Notices that the phone leaves Wi-Fi for mobile data, or the other way round, and lets [AutoConnectService] act.
 *
 * Nothing runs in between: Android itself wakes the app when the awaited network has come. Each request
 * is answered once, so the opposite network is awaited after every change.
 */
class AutoConnectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!isEnabled()) return
        val awaited = if (intent.getIntExtra(EXTRA_TRANSPORT, -1) == NetworkCapabilities.TRANSPORT_WIFI) Link.WIFI else Link.MOBILE
        val answer = goAsync()
        thread {
            try {
                // The network that is leaving may still be named for a moment.
                val until = SystemClock.elapsedRealtime() + SETTLE_MS
                while (intent.action != ACTION_AWAIT && link(context) != awaited && SystemClock.elapsedRealtime() < until) Thread.sleep(250)
                act(context, awaited, isLast = intent.action == ACTION_AWAIT)
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "AutoConnect: failed", e)
            } finally {
                answer.finish()
            }
        }
    }

    private fun act(context: Context, awaited: Link, isLast: Boolean) {
        // Mobile data stays up for half a minute after Wi-Fi has come. Asking again at once would never end. When the time
        // comes the phone may well be on the awaited network: Wi-Fi was turned off again meanwhile.
        if (link(context) != awaited) return if (isLast) arm(context) else awaitLater(context, transportOf(awaited))
        val isRunning = CoreServiceManager.isOn()
        val hasWork = if (awaited == Link.WIFI) isRunning else !isRunning && canConnect(context)
        if (hasWork && start(context, awaited)) return
        arm(context)
    }

    companion object {
        private const val ACTION_CHANGED = "com.v2ray.ang.action.NETWORK_CHANGED"
        private const val ACTION_AWAIT = "com.v2ray.ang.action.AWAIT_NETWORK"
        private const val EXTRA_TRANSPORT = "transport"
        private const val PREF_REQUEST = "auto_connect_request"
        private const val SETTLE_MS = 5_000L
        private const val AFTER_LINGER_MS = 12_000L

        private fun isEnabled() = MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_CONNECT, true)

        /** Call it when the app opens and when the setting changed. Awaits the network the phone is not on. */
        fun arm(context: Context) {
            if (isEnabled()) await(context, if (link(context) == Link.MOBILE) NetworkCapabilities.TRANSPORT_WIFI else NetworkCapabilities.TRANSPORT_CELLULAR)
            else forget(context)
        }

        /** After a restart of the phone nothing has changed, but mobile data may be on already. */
        fun begin(context: Context) {
            if (isEnabled() && link(context) == Link.MOBILE && canConnect(context) && start(context, Link.MOBILE)) return
            arm(context)
        }

        /** False for what only the user can change: no server, VPN never allowed or another VPN app in use. */
        fun canConnect(context: Context) = MmkvManager.decodeAllServerList().isNotEmpty() &&
            (!SettingsManager.isVpnMode() || VpnService.prepare(context) == null)

        /** Android lets an app that may run a VPN start this from the background. */
        private fun start(context: Context, link: Link): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, AutoConnectService::class.java).putExtra(AutoConnectService.EXTRA_WIFI, link == Link.WIFI))
            true
        } catch (e: RuntimeException) {
            LogUtil.e(AppConfig.TAG, "AutoConnect: cannot start", e)
            false
        }

        /** Looks at every network: the active one is the VPN, which still names the old network right after a change. */
        @Suppress("DEPRECATION")
        fun link(context: Context): Link {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val networks = connectivity.allNetworks.mapNotNull(connectivity::getNetworkCapabilities)
                .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
            return when {
                // A Wi-Fi without internet does not replace mobile data.
                networks.any {
                    (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                } -> Link.WIFI
                networks.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } -> Link.MOBILE
                else -> Link.NONE
            }
        }

        private fun pending(context: Context, action: String, request: Int, transport: Int, flags: Int) = PendingIntent.getBroadcast(
            context, 0, Intent(context, AutoConnectReceiver::class.java).setAction(action).setData(Uri.parse("neko:$request")).putExtra(EXTRA_TRANSPORT, transport), flags
        )

        private fun forget(context: Context) {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            pending(context, ACTION_CHANGED, MmkvManager.decodeSettingsInt(PREF_REQUEST, 0), 0, PendingIntent.FLAG_NO_CREATE or MUTABLE)
                ?.let { runCatching { connectivity.unregisterNetworkCallback(it) }; it.cancel() }
        }

        private fun await(context: Context, transport: Int) {
            forget(context)
            // Android drops an answered request 5 seconds later, with every request whose intent looks the same. The number
            // is in the data, because Android does not compare request codes there.
            val number = (MmkvManager.decodeSettingsInt(PREF_REQUEST, 0) + 1) % 1000
            MmkvManager.encodeSettings(PREF_REQUEST, number)
            val request = NetworkRequest.Builder().addTransportType(transport).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply {
                // A Wi-Fi without internet does not replace mobile data. Mobile data may well need the VPN to work at all.
                if (transport == NetworkCapabilities.TRANSPORT_WIFI) addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                // Many phones keep mobile data ready behind Wi-Fi. Only mobile data in use counts.
                else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND)
            }.build()
            try {
                (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).registerNetworkCallback(
                    request, pending(context, ACTION_CHANGED, number, transport, PendingIntent.FLAG_UPDATE_CURRENT or MUTABLE)
                )
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "AutoConnect: cannot watch the network", e)
            }
        }

        private fun transportOf(link: Link) = if (link == Link.WIFI) NetworkCapabilities.TRANSPORT_WIFI else NetworkCapabilities.TRANSPORT_CELLULAR

        private fun awaitLater(context: Context, transport: Int) {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val at = SystemClock.elapsedRealtime() + AFTER_LINGER_MS
            val again = pending(context, ACTION_AWAIT, 0, transport, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            // Before Android 9 mobile data in use cannot be told from mobile data kept ready, so this comes again and
            // again on Wi-Fi. It must not wake the phone then; someone who turns Wi-Fi off has it awake.
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) AlarmManager.ELAPSED_REALTIME_WAKEUP else AlarmManager.ELAPSED_REALTIME
            val isExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            try {
                if (isExact) alarms.setExact(type, at, again) else alarms.set(type, at, again)
            } catch (_: SecurityException) {
                alarms.set(type, at, again)
            }
        }

        /** Android adds the network to the intent. */
        private val MUTABLE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    }
}
