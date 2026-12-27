package com.v2ray.ang.util

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Looks names up with the name servers of the network itself. With a "Private DNS" provider set, Android asks
 * only that one. Where it is out of reach, such as on a plan that opens nothing without the VPN, no name
 * resolves and the VPN could not even find its own server.
 */
object PlainDns {
    private val WAITS_MS = longArrayOf(600, 1_000, 1_400)
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28
    private val random = SecureRandom()

    /** The user chose a "Private DNS" provider, and Android asks no other. */
    fun hasProvider(): Boolean = runCatching { providerNetwork() != null }.getOrDefault(false)

    private fun providerNetwork(): Pair<Network, LinkProperties>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val connectivity = AngApplication.application.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return null
        return connectivity.getLinkProperties(network)?.takeIf { it.privateDnsServerName != null }?.let { network to it }
    }

    /** Null when the way of the system is to be used: no provider is set, or the network did not answer. */
    fun lookup(host: String): List<InetAddress>? = runCatching {
        if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_PRIVATE_DNS, true)) return null
        val (network, link) = providerNetwork() ?: return null
        DatagramSocket().use {
            network.bindSocket(it)
            ask(it, link.dnsServers.map { server -> InetSocketAddress(server, 53) }, host).ifEmpty { null }
        }
    }.getOrNull()

    /**
     * Asks every server at once for IPv4 and IPv6, and again when a packet got lost. The first server that
     * answered both decides; what has come when the time is over counts.
     */
    internal fun ask(socket: DatagramSocket, servers: List<InetSocketAddress>, host: String): List<InetAddress> {
        val open = HashMap<Pair<SocketAddress, Int>, Int>()
        servers.forEach { server ->
            val first = random.nextInt(0x10000)
            open[server to first] = TYPE_A
            open[server to (first xor 1)] = TYPE_AAAA
        }
        val found = HashMap<SocketAddress, List<InetAddress>>()
        for (wait in WAITS_MS) {
            open.forEach { (to, type) ->
                // One server may be out of reach while another answers.
                question(to.second, host, type).let { runCatching { socket.send(DatagramPacket(it, it.size, to.first)) } }
            }
            val end = System.nanoTime() + wait * 1_000_000L
            while (open.isNotEmpty()) {
                val left = ((end - System.nanoTime()) / 1_000_000).toInt()
                if (left <= 0) break
                socket.soTimeout = left
                val packet = DatagramPacket(ByteArray(1500), 1500)
                if (runCatching { socket.receive(packet) }.isFailure) continue
                val answer = packet.data.copyOf(packet.length)
                val from = packet.socketAddress
                // Only a server that was asked may answer, and only what it was asked.
                if (answer.size < 12 || open.remove(from to (ByteBuffer.wrap(answer).short.toInt() and 0xffff)) == null) continue
                found[from] = found[from].orEmpty() + runCatching { addresses(answer) }.getOrDefault(emptyList())
                if (found[from]!!.isNotEmpty() && open.keys.none { it.first == from }) return found[from]!!.sortedBy { it.address.size }
            }
            if (open.isEmpty()) break
            found.values.firstOrNull { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    internal fun question(id: Int, host: String, type: Int): ByteArray = ByteArrayOutputStream().apply {
        fun short(value: Int) { write(value shr 8); write(value) }
        // One question, recursion wanted.
        listOf(id, 0x0100, 1, 0, 0, 0).forEach(::short)
        host.trimEnd('.').split('.').map(String::toByteArray).forEach {
            require(it.size in 1..63)
            write(it.size)
            write(it)
        }
        write(0)
        short(type)
        short(1)
    }.toByteArray()

    /** Every address in an answer. The names in between, such as those of a CDN, are passed over. */
    internal fun addresses(answer: ByteArray): List<InetAddress> {
        val data = ByteBuffer.wrap(answer)
        fun short() = data.short.toInt() and 0xffff
        fun skipName() {
            while (true) {
                val length = data.get().toInt() and 0xff
                if (length == 0) return
                if (length >= 0xc0) { data.get(); return }
                data.position(data.position() + length)
            }
        }
        data.position(4)
        val questions = short()
        val answers = short()
        data.position(12)
        repeat(questions) { skipName(); data.position(data.position() + 4) }
        return List(answers) {
            skipName()
            val type = short()
            data.position(data.position() + 6)
            val content = ByteArray(short()).also(data::get)
            content.takeIf { type == TYPE_A && it.size == 4 || type == TYPE_AAAA && it.size == 16 }?.let(InetAddress::getByAddress)
        }.filterNotNull()
    }
}
