package com.v2ray.ang.handler

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.content.FileProvider
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Looks for a newer release on GitHub, downloads it and hands it to the system's installer. */
object AppUpdate {
    private const val CHECK_EVERY_MS = 3 * 60 * 60_000L
    private const val LATER_MS = 24 * 60 * 60_000L
    private const val MAX_BYTES = 300L * 1024 * 1024

    /** What GitHub answers for a release, as far as it is used. */
    internal data class Answer(
        val tag_name: String? = null,
        val name: String? = null,
        val body: String? = null,
        val html_url: String? = null,
        val assets: List<Asset>? = null
    ) {
        data class Asset(val name: String? = null, val size: Long = 0, val digest: String? = null, val browser_download_url: String? = null)
    }

    /** [apk] is null when the release has no file for this phone; then only [page] helps. */
    data class Release(val version: String, val notes: String, val page: String, val apk: Apk?)
    data class Apk(val url: String, val size: Long, val sha256: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkedAt = 0L

    private val _found = MutableStateFlow<Release?>(null)
    val found: StateFlow<Release?> = _found.asStateFlow()

    /** Call it whenever the main screen comes to the front. */
    fun checkIfOld(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (checkedAt != 0L && now - checkedAt < CHECK_EVERY_MS) return
        // The first check after a start removes the file of the last update.
        val isFirst = checkedAt == 0L
        checkedAt = now
        scope.launch {
            if (isFirst && _found.value == null) file(context).delete()
            // Through the VPN first: GitHub does not open on every network.
            val text = ports().firstNotNullOfOrNull {
                HttpUtil.getUrlContent(request(AppConfig.NEKO_RELEASE_API, it))
            }
            if (text == null) {
                checkedAt = 0
                return@launch
            }
            val release = parse(text, Build.SUPPORTED_ABIS.toList()) ?: return@launch
            if (!isNewer(release.version, BuildConfig.VERSION_NAME)) return@launch
            val waits = MmkvManager.decodeSettingsString(AppConfig.PREF_UPDATE_LATER)?.split(' ')
            val until = waits?.getOrNull(1)?.toLongOrNull() ?: 0
            if (waits?.firstOrNull() == release.version && System.currentTimeMillis() in until - LATER_MS..until) return@launch
            _found.value = release
        }
    }

    fun later() {
        _found.value?.let { MmkvManager.encodeSettings(AppConfig.PREF_UPDATE_LATER, "${it.version} ${System.currentTimeMillis() + LATER_MS}") }
        _found.value = null
    }

    fun file(context: Context) = File(context.cacheDir, "update.apk")

    /** Downloads [apk] and opens the installer. False when the file did not arrive whole. */
    suspend fun install(context: Context, apk: Apk): Boolean = withContext(Dispatchers.IO) {
        val file = file(context)
        try {
            val arrived = ports().any {
                HttpUtil.downloadToFile(request(apk.url, it), file, MAX_BYTES) == HttpUtil.DownloadResult.Success && isWhole(file, apk)
            }
            // Android itself refuses a file of this package that another key signed.
            if (!arrived || context.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName != context.packageName) {
                LogUtil.w(AppConfig.TAG, "Update: the downloaded file is not usable")
                file.delete()
                return@withContext false
            }
            // "Later" during the download.
            ensureActive()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.cache", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Update: failed to install", e)
            false
        }
    }

    /** Through the VPN while something answers there, then directly. */
    internal fun ports() = SettingsManager.getHttpPort().let { if (SpeedtestManager.isOpen(it)) listOf(it, 0) else listOf(0) }

    internal fun request(url: String, port: Int) = UrlContentRequest(
        url = url, httpPort = port,
        proxyUsername = SettingsManager.getSocksUsername(), proxyPassword = SettingsManager.getSocksPassword()
    )

    private fun isWhole(file: File, apk: Apk): Boolean {
        if (file.length() != apk.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) digest.update(buffer, 0, input.read(buffer).takeIf { it > 0 } ?: break)
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == apk.sha256
    }

    internal fun parse(json: String, abis: List<String>): Release? {
        val answer = runCatching { JsonUtil.fromJson(json, Answer::class.java) }.getOrNull() ?: return null
        val version = listOf(answer.tag_name, answer.name).firstNotNullOfOrNull { VERSION.find(it.orEmpty())?.value } ?: return null
        val apks = answer.assets.orEmpty().filter { it.name.orEmpty().let { n -> n.startsWith("Android", true) && n.endsWith(".apk", true) } }
        val apk = (abis + "universal").firstNotNullOfOrNull { abi -> apks.find { it.name.orEmpty().endsWith("_$abi.apk", true) } }
        val sha256 = apk?.digest.orEmpty().removePrefix("sha256:")
        return Release(
            version = version,
            notes = plain(answer.body.orEmpty()),
            page = answer.html_url?.takeIf { it.startsWith("https://github.com/") } ?: AppConfig.NEKO_RELEASES_URL,
            apk = apk?.browser_download_url?.takeIf { it.startsWith("https://github.com/") && sha256.length == 64 }?.let { Apk(it, apk.size, sha256) }
        )
    }

    private val VERSION = Regex("""\d+(\.\d+)+""")

    internal fun isNewer(version: String, than: String): Boolean {
        val a = version.split('.').map { it.toIntOrNull() ?: 0 }
        val b = than.split('.').map { it.toIntOrNull() ?: 0 }
        return (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } == 1
    }

    /** The notes without Markdown signs. */
    internal fun plain(markdown: String): String = markdown.replace("\r\n", "\n").lines().joinToString("\n") {
        it.replace(Regex("""^\s*#+\s*"""), "")
            .replace(Regex("""^(\s*)[-*+]\s+"""), "$1• ")
            .replace(Regex("""!?\[([^]]*)]\([^)]*\)"""), "$1")
            .replace(Regex("""\*\*|__|`"""), "")
            .trimEnd()
    }.replace(Regex("\n{3,}"), "\n\n").trim()
}
