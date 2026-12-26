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
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil

/**
 * Turns the VPN on when the phone leaves Wi-Fi for mobile data, and off when Wi-Fi is back.
 *
 * Nothing runs in between: Android itself wakes the app when the awaited network has come. Each request
 * is answered once, so the opposite network is awaited after every change.
 */
class AutoConnectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val awaited = intent.getIntExtra(EXTRA_TRANSPORT, -1)
        if (!isEnabled() || awaited < 0) return
        if (intent.action == ACTION_AWAIT) return await(context, awaited)
        val onWifi = isOnWifi(context)
        if (onWifi != (awaited == NetworkCapabilities.TRANSPORT_WIFI)) {
            // Mobile data stays up for half a minute after Wi-Fi has come. Asking again at once would never end.
            awaitLater(context, awaited)
            return
        }
        LogUtil.i(AppConfig.TAG, "AutoConnect: on Wi-Fi: $onWifi")
        if (onWifi) LauncherManager.stopService(context) else connect(context)
        await(context, if (onWifi) NetworkCapabilities.TRANSPORT_CELLULAR else NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun connect(context: Context) {
        if (MmkvManager.getSelectServer().isNullOrEmpty() || CoreServiceManager.isRunning()) return
        // Never asked yet, or another VPN app is in use: only the user can change that.
        if (SettingsManager.isVpnMode() && VpnService.prepare(context) != null) return
        LauncherManager.startService(context)
    }

    companion object {
        private const val ACTION_CHANGED = "com.v2ray.ang.action.NETWORK_CHANGED"
        private const val ACTION_AWAIT = "com.v2ray.ang.action.AWAIT_NETWORK"
        private const val EXTRA_TRANSPORT = "transport"
        private const val PREF_REQUEST = "auto_connect_request"
        private const val AFTER_LINGER_MS = 45_000L

        private fun isEnabled() = MmkvManager.decodeSettingsBool(AppConfig.PREF_AUTO_CONNECT, true)

        /** Call it when the app opens, after a restart of the phone and when the setting changed. */
        fun arm(context: Context) {
            if (isEnabled()) await(context, if (isOnWifi(context)) NetworkCapabilities.TRANSPORT_CELLULAR else NetworkCapabilities.TRANSPORT_WIFI)
            else forget(context)
        }

        /** Looks at every network: the active one is the VPN, which still names the old network right after a change. */
        @Suppress("DEPRECATION")
        private fun isOnWifi(context: Context): Boolean {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            return connectivity.allNetworks.mapNotNull(connectivity::getNetworkCapabilities).any {
                (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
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

        private fun awaitLater(context: Context, transport: Int) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + AFTER_LINGER_MS,
                pending(context, ACTION_AWAIT, 0, transport, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        }

        /** Android adds the network to the intent. */
        private val MUTABLE = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    }
}
