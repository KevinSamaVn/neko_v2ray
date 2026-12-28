package com.v2ray.ang.handler

import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import dalvik.system.BaseDexClassLoader
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** The parts the app cannot work without, and how to get back one that is missing or damaged. */
object AppResources {
    private class Source(val url: String, val sha256: String)

    private val DATA = mapOf(
        AppConfig.GEOIP_DAT to Source(BuildConfig.GEOIP_URL, BuildConfig.GEOIP_SHA256),
        AppConfig.GEOSITE_DAT to Source(BuildConfig.GEOSITE_URL, BuildConfig.GEOSITE_SHA256),
    )

    /** The core and the tunnel. Android allows no program code from elsewhere, so these need the right APK. */
    private val PROGRAMS = listOf("gojni", "hev-socks5-tunnel")
    private const val MAX_BYTES = 100L shl 20

    /** Names of the files that are missing or damaged. [programs] cannot be brought by [repair]. */
    data class Report(val data: List<String>, val programs: List<String>) {
        val isFine get() = data.isEmpty() && programs.isEmpty()
    }

    fun check(context: Context): Report {
        val loader = context.classLoader as? BaseDexClassLoader
        return Report(
            data = DATA.keys.filterNot { isWhole(file(context, it)) },
            programs = if (loader == null) emptyList() else PROGRAMS.filter { loader.findLibrary(it) == null }.map { "lib$it.so" }
        )
    }

    /** Brings back the data files: out of the APK, or else from where the app was built with them. Needs a while. */
    fun repair(context: Context): Report {
        check(context).data.forEach { name -> if (!copy(context, name)) download(context, name) }
        return check(context)
    }

    private fun file(context: Context, name: String) = File(Utils.userAssetPath(context), name)

    /** False when the APK does not hold it, or the phone has no room. The old file is replaced only by a whole one. */
    fun copy(context: Context, name: String): Boolean = replace(context, name) { target ->
        context.assets.open(name).use { input -> target.outputStream().use(input::copyTo) }
        isWhole(target)
    }

    private fun download(context: Context, name: String): Boolean {
        val source = DATA.getValue(name)
        return AppUpdate.ports().any { port ->
            replace(context, name) { target ->
                HttpUtil.downloadToFile(AppUpdate.request(source.url, port), target, MAX_BYTES) == HttpUtil.DownloadResult.Success &&
                    sha256(target) == source.sha256
            }
        }
    }

    private fun replace(context: Context, name: String, fill: (File) -> Boolean): Boolean {
        val target = file(context, name)
        val new = File(target.path + ".new")
        return try {
            target.parentFile?.mkdirs()
            fill(new) && new.renameTo(target)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Resource $name could not be put in place", e)
            false
        } finally {
            new.delete()
        }
    }

    /**
     * Whether a list of domains or addresses is there to its last byte. It is a row of entries, each with its length
     * before it. The content is not compared, since users update these files on their own.
     */
    internal fun isWhole(file: File): Boolean = try {
        if (!file.isFile || file.length() == 0L) false
        else RandomAccessFile(file, "r").use { data ->
            val end = data.length()
            var at = 0L
            while (at < end) {
                data.seek(at)
                if (data.read() != 0x0A) return false
                var length = 0L
                var shift = 0
                do {
                    val byte = data.read()
                    if (byte < 0 || shift > 28) return false
                    length = length or ((byte and 0x7F).toLong() shl shift)
                    shift += 7
                } while (byte and 0x80 != 0)
                at = data.filePointer + length
            }
            at == end
        }
    } catch (_: java.io.IOException) {
        false
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
