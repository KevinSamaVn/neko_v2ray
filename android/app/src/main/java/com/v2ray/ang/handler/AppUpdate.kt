package com.v2ray.ang.handler

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Looks for a newer release on GitHub, and gives the link to its file. The browser downloads it: an app that installs others itself
 * is refused by some phones.
 */
object AppUpdate {
    private const val CHECK_EVERY_MS = 3 * 60 * 60_000L
    private const val LATER_MS = 24 * 60 * 60_000L

    /** What GitHub answers for a release, as far as it is used. */
    internal data class Answer(
        val tag_name: String? = null,
        val name: String? = null,
        val body: String? = null,
        val html_url: String? = null,
        val assets: List<Asset>? = null
    ) {
        data class Asset(val name: String? = null, val browser_download_url: String? = null)
    }

    /** [apk] is the link to the file, null when the release has no file for this phone; then only [page] helps. */
    data class Release(val version: String, val notes: String, val page: String, val apk: String?)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkedAt = 0L

    private val _found = MutableStateFlow<Release?>(null)
    val found: StateFlow<Release?> = _found.asStateFlow()

    /** Call it whenever the main screen comes to the front. */
    fun checkIfOld(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (checkedAt != 0L && now - checkedAt < CHECK_EVERY_MS) return
        checkedAt = now
        scope.launch {
            // What 1.0.8 downloaded.
            File(context.cacheDir, "update.apk").delete()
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

    /** Through the VPN while something answers there, then directly. */
    internal fun ports() = SettingsManager.getHttpPort().let { if (SpeedtestManager.isOpen(it)) listOf(it, 0) else listOf(0) }

    internal fun request(url: String, port: Int) = UrlContentRequest(
        url = url, httpPort = port,
        proxyUsername = SettingsManager.getSocksUsername(), proxyPassword = SettingsManager.getSocksPassword()
    )

    internal fun parse(json: String, abis: List<String>): Release? {
        val answer = runCatching { JsonUtil.fromJson(json, Answer::class.java) }.getOrNull() ?: return null
        val version = listOf(answer.tag_name, answer.name).firstNotNullOfOrNull { VERSION.find(it.orEmpty())?.value } ?: return null
        val apks = answer.assets.orEmpty().filter { it.name.orEmpty().let { n -> n.startsWith("Android", true) && n.endsWith(".apk", true) } }
        val apk = (abis + "universal").firstNotNullOfOrNull { abi -> apks.find { it.name.orEmpty().endsWith("_$abi.apk", true) } }
        return Release(
            version = version,
            notes = plain(answer.body.orEmpty()),
            page = answer.html_url?.takeIf { it.startsWith("https://github.com/") } ?: AppConfig.NEKO_RELEASES_URL,
            apk = apk?.browser_download_url?.takeIf { it.startsWith("https://github.com/") }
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
