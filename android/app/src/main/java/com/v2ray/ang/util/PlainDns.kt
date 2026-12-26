package com.v2ray.ang.util

import android.net.ConnectivityManager
import android.os.Build
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Looks names up with the name servers of the network itself. With a "Private DNS" provider set, Android asks
 * only that one. Where it is out of reach, such as on a plan that opens nothing without the VPN, no name
 * resolves and the VPN could not even find its own server.
 */
object PlainDns {
    private const val TIMEOUT_MS = 1_500
    private const val TYPE_A = 1
    private const val TYPE_AAAA = 28
    private val random = SecureRandom()

    /** Null when the way of the system is to be used: no provider is set, or the network did not answer. */
    fun lookup(host: String): List<InetAddress>? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !MmkvManager.decodeSettingsBool(AppConfig.PREF_PRIVATE_DNS, true)) return null
        val connectivity = AngApplication.application.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork ?: return null
        val link = connectivity.getLinkProperties(network)?.takeIf { it.privateDnsServerName != null } ?: return null
        link.dnsServers.firstNotNullOfOrNull { server ->
            runCatching { DatagramSocket().use { network.bindSocket(it); ask(it, server, host) } }.getOrNull()?.ifEmpty { null }
        }
    }.getOrNull()

    /** IPv4 and IPv6 at once; what has come when the time is over counts. */
    private fun ask(socket: DatagramSocket, server: InetAddress, host: String): List<InetAddress> {
        // Only this server may answer.
        socket.connect(server, 53)
        val asked = listOf(TYPE_A, TYPE_AAAA).associateBy { random.nextInt(0x10000) }
        asked.forEach { (id, type) -> question(id, host, type).let { socket.send(DatagramPacket(it, it.size)) } }
        val found = ArrayList<InetAddress>()
        val open = asked.keys.toMutableSet()
        val end = System.nanoTime() + TIMEOUT_MS * 1_000_000L
        while (open.isNotEmpty()) {
            val left = ((end - System.nanoTime()) / 1_000_000).toInt()
            if (left <= 0) break
            socket.soTimeout = left
            val packet = DatagramPacket(ByteArray(1500), 1500)
            if (runCatching { socket.receive(packet) }.isFailure) break
            val answer = packet.data.copyOf(packet.length)
            if (answer.size < 12 || !open.remove(ByteBuffer.wrap(answer).short.toInt() and 0xffff)) continue
            runCatching { found += addresses(answer) }
        }
        return found.sortedBy { it.address.size }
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
