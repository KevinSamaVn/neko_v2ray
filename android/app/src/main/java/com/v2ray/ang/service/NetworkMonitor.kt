package com.v2ray.ang.service

import android.os.Build
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.v2ray.ang.AppConfig
import com.v2ray.ang.extension.delay
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Watches the network that carries the tunnel and reports topology changes.
 *
 * Cellular -> Wi-Fi is a make-before-break handover: the new network is announced while the old one
 * is still connected, so the socket to the server is never reset and the core keeps using a dead
 * connection. Deciding that a handover happened is what this class is for, acting on it is not.
 *
 * Only used from Android P and above, see CoreServiceManager.startNetworkMonitor().
 * [onHandover] is invoked on a background thread after the debounce window and may block.
 */
class NetworkMonitor(
    private val connectivity: ConnectivityManager,
    private val onUnderlyingNetworksChanged: (Array<Network>?) -> Unit,
    private val onHandover: () -> Unit,
) {
    private companion object {
        const val HANDOVER_DEBOUNCE_MS = 1000L

        /** After a time without any network nothing works that could be cut. */
        const val RETURN_DEBOUNCE_MS = 200L
    }

    @Volatile
    private var upstream: Network? = null

    /** Addresses of [upstream]; connections made from an address that is gone never answer again. */
    private var addresses: Set<String> = emptySet()

    /** Provider of "Private DNS", empty for none, null until the network told it. */
    private var privateDns: String? = null

    /** Network the core was last started on, kept while there is none. */
    private var carrier: Network? = null

    /** False only while Android has said that there is no usable network. */
    @Volatile
    var isOnline = true
        private set
    private var handoverJob: Job? = null
    private var registered = false

    /**
     * Unfortunately registerDefaultNetworkCallback is going to return our VPN interface:
     * https://android.googlesource.com/platform/frameworks/base/+/dda156ab0c5d66ad82bdcf76cda07cbc0a9c8a2e
     *
     * This makes doing a requestNetwork with REQUEST necessary so that we don't get ALL possible networks that
     * satisfies default network capabilities but only THE default network. Unfortunately we need to have
     * android.permission.CHANGE_NETWORK_STATE to be able to call requestNetwork.
     *
     * Source: https://android.googlesource.com/platform/frameworks/base/+/2df4c7d/services/core/java/com/android/server/ConnectivityService.java#887
     */
    private val request by lazy {
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previous = carrier
            val debounce = if (isOnline) HANDOVER_DEBOUNCE_MS else RETURN_DEBOUNCE_MS
            upstream = network
            carrier = network
            isOnline = true
            addresses = emptySet()
            onUnderlyingNetworksChanged(arrayOf(network))
            if (previous != null && previous != network) {
                scheduleHandover("network $network", debounce)
            }
        }

        // Android follows the capabilities of the underlying network by itself. Naming it again on
        // every change of signal strength made each app believe that its network had changed.

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (network != upstream) return
            // The core treats "Private DNS" with a provider and without one differently.
            val provider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) linkProperties.privateDnsServerName.orEmpty() else ""
            val known = privateDns
            privateDns = provider
            if (known != null && known != provider) scheduleHandover("Private DNS setting on $network")
            val now = stableAddresses(linkProperties.linkAddresses.mapNotNull { it.address })
            val before = addresses
            if (now.isEmpty()) return
            addresses = now
            // Mobile networks hand out a new address without announcing a new network.
            if (addressesReplaced(before, now)) scheduleHandover("new address on $network")
        }

        override fun onLost(network: Network) {
            if (network != upstream) return
            upstream = null
            isOnline = false
            onUnderlyingNetworksChanged(null)
        }
    }

    /**
     * Starts watching. Safe to call more than once, only the first call registers.
     */
    fun register() {
        if (registered) return
        try {
            connectivity.requestNetwork(request, callback)
            registered = true
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "NetworkMonitor: Failed to request network", e)
        }
    }

    /**
     * Stops watching and drops the tracked state. Safe to call more than once.
     */
    fun unregister() {
        handoverJob?.cancel()
        handoverJob = null
        upstream = null
        carrier = null
        privateDns = null
        addresses = emptySet()
        isOnline = true
        if (!registered) return
        registered = false
        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "NetworkMonitor: Failed to unregister callback", e)
        }
    }

    private fun scheduleHandover(what: String, debounce: Long = HANDOVER_DEBOUNCE_MS) {
        LogUtil.i(AppConfig.TAG, "NetworkMonitor: Upstream is now $what")
        handoverJob?.cancel()
        handoverJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                delay(debounce)
                onHandover()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "NetworkMonitor: Failed to handle upstream change", e)
            }
        }
    }
}

/** IPv4 addresses and IPv6 prefixes: the rest of an IPv6 address changes by design. */
internal fun stableAddresses(addresses: List<InetAddress>): Set<String> =
    addresses.filterNot { it.isLinkLocalAddress || it.isLoopbackAddress }.mapNotNull {
        when (it) {
            // 464XLAT gives every phone the same 192.0.0.x address, which says nothing.
            is Inet4Address -> it.hostAddress?.takeUnless { ip -> ip.startsWith("192.0.0.") }
            is Inet6Address -> it.address.take(8).joinToString("") { b -> "%02x".format(b) }
            else -> null
        }
    }.toSet()

/** True when connections made with the addresses [before] have lost theirs. */
internal fun addressesReplaced(before: Set<String>, now: Set<String>): Boolean {
    if (before.isEmpty() || now.isEmpty()) return false
    val v4Before = before.filter { '.' in it }
    val v4Now = now.filter { '.' in it }
    if (v4Before.isNotEmpty() && v4Now.isNotEmpty()) return v4Before.none { it in v4Now }
    return before.none { it in now }
}
