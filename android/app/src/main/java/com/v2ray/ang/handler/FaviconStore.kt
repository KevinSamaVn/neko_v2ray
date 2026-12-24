package com.v2ray.ang.handler

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.SiteIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.Collections

/**
 * Site icons of the subscriptions, keyed by host. Only the site's front page and its icon are asked
 * for, never the subscription link, whose path is a secret. An icon is kept for a week; a site
 * without one is asked again after some minutes, because it may just have been out of reach.
 */
object FaviconStore {
    private const val FOLDER = "site-icons"
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
    private const val RETRY_MS = 10L * 60 * 1000

    // Picture hosts and site protection often turn away clients that do not look like a browser.
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"
    private const val MAX_BYTES = 8L * 1024 * 1024
    private const val TIMEOUT_MS = 10_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(2)
    private val busy = Collections.synchronizedSet(HashSet<String>())

    private val _icons = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val icons: StateFlow<Map<String, ImageBitmap>> = _icons.asStateFlow()

    /** Shows the stored icons of [hosts] and fetches the ones that are missing or old. */
    fun refresh(context: Context, hosts: Collection<String>) {
        val app = context.applicationContext
        hosts.toSet().filter { it.isNotEmpty() && busy.add(it) }.forEach { host ->
            scope.launch {
                try {
                    gate.withPermit { load(app, host) }
                } catch (e: Exception) {
                    LogUtil.w(AppConfig.TAG, "No icon for a subscription site: ${e.javaClass.simpleName}")
                } finally {
                    busy.remove(host)
                }
            }
        }
    }

    private fun load(context: Context, host: String) {
        val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
        val file = File(folder, SiteIcons.fileName(host))
        val age = System.currentTimeMillis() - file.lastModified()
        // An empty file records that the site had no icon.
        if (file.length() > 0) publish(host, decode(file))
        if (file.exists() && age in 0 until (if (file.length() > 0) KEEP_MS else RETRY_MS)) return

        val fetched = File(folder, "${file.name}.tmp")
        val icon = SiteIcons.sites(host).firstNotNullOfOrNull { site -> fetch(site, fetched) }
        if (icon != null) {
            // Decoded small: some sites use a picture of many megabytes.
            file.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            publish(host, icon)
        } else if (file.length() == 0L) {
            file.writeBytes(ByteArray(0))
            file.setLastModified(System.currentTimeMillis())
        }
        fetched.delete()
    }

    private fun fetch(site: String, target: File): Bitmap? {
        val page = download("https://$site/", target)?.let { target.readText() }.orEmpty()
        return SiteIcons.candidates(site, page).firstNotNullOfOrNull { link -> download(link, target, "https://$site/")?.let(::decode) }
    }

    private fun download(url: String, target: File, page: String? = null): File? {
        val viaProxy = UrlContentRequest(
            url = url,
            timeout = TIMEOUT_MS,
            userAgent = USER_AGENT,
            requestHeaders = page?.let { """{"Referer":"$it"}""" },
            httpPort = SettingsManager.getHttpPort(),
            proxyUsername = SettingsManager.getSocksUsername(),
            proxyPassword = SettingsManager.getSocksPassword(),
        )
        for (request in listOf(viaProxy, viaProxy.copy(httpPort = 0, proxyUsername = null, proxyPassword = null))) {
            when (HttpUtil.downloadToFile(request, target, MAX_BYTES)) {
                HttpUtil.DownloadResult.Success -> return target
                HttpUtil.DownloadResult.NotFound -> return null
                else -> Unit
            }
        }
        return null
    }

    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 96) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun publish(host: String, icon: Bitmap?) {
        if (icon != null) _icons.update { it + (host to icon.asImageBitmap()) }
    }
}
