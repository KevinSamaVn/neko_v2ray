package com.v2ray.ang.handler

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.ImageColors
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * The user's own picture behind every screen. The picture is copied into the app, so a deleted
 * photo or a dead link does not take it away.
 */
object AppBackground {

    data class State(
        val file: File? = null,
        /** How much of the page colour covers the picture, in percent. */
        val dim: Int = DEFAULT_DIM,
        val useImageColor: Boolean = false,
        /** Main colour of the picture as ARGB, or null when there is none. */
        val seed: Int? = null,
    )

    enum class Result { Done, BadLink, DownloadFailed, NotAnImage, TooLarge }

    const val DEFAULT_DIM = 35
    const val MAX_DIM = 90
    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val FOLDER = "background"
    private val EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun load(context: Context) {
        val name = MmkvManager.decodeSettingsString(AppConfig.PREF_BACKGROUND_FILE, "").orEmpty()
        _state.value = State(
            file = name.takeIf { it.isNotEmpty() }?.let { File(folder(context), File(it).name) }?.takeIf { it.isFile },
            dim = MmkvManager.decodeSettingsString(AppConfig.PREF_BACKGROUND_DIM, "")?.toIntOrNull()?.coerceIn(0, MAX_DIM) ?: DEFAULT_DIM,
            useImageColor = MmkvManager.decodeSettingsBool(AppConfig.PREF_BACKGROUND_THEME, false),
            seed = MmkvManager.decodeSettingsString(AppConfig.PREF_BACKGROUND_SEED, "")?.toIntOrNull(),
        )
    }

    /** An https link whose path ends in a picture's extension; a query after it is fine. */
    fun isImageLink(link: String): Boolean {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty()) return false
        return uri.path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT) in EXTENSIONS
    }

    fun setDim(percent: Int) {
        val dim = percent.coerceIn(0, MAX_DIM)
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_DIM, dim.toString())
        _state.update { it.copy(dim = dim) }
    }

    fun setUseImageColor(on: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_THEME, on)
        _state.update { it.copy(useImageColor = on) }
        if (on) ThemeManager.setDynamicColorEnabled(false)
    }

    suspend fun setFromGallery(context: Context, uri: Uri): Result = install(context) { target ->
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) return@install Result.TooLarge
                    output.write(buffer, 0, n)
                }
            }
            Result.Done
        } ?: Result.NotAnImage
    }

    suspend fun setFromLink(context: Context, link: String): Result {
        if (!isImageLink(link)) return Result.BadLink
        return install(context) { target ->
            // Through the running proxy first, as for subscriptions, then directly.
            val viaProxy = UrlContentRequest(
                url = link.trim(),
                httpPort = SettingsManager.getHttpPort(),
                proxyUsername = SettingsManager.getSocksUsername(),
                proxyPassword = SettingsManager.getSocksPassword(),
            )
            for (request in listOf(viaProxy, UrlContentRequest(url = link.trim()))) {
                when (HttpUtil.downloadToFile(request, target, MAX_BYTES)) {
                    HttpUtil.DownloadResult.Success -> return@install Result.Done
                    HttpUtil.DownloadResult.TooLarge -> return@install Result.TooLarge
                    else -> Unit
                }
            }
            Result.DownloadFailed
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_FILE, "")
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_SEED, "")
        _state.update { it.copy(file = null, seed = null) }
        keepOnly(context, null)
    }

    private suspend fun install(context: Context, fetch: (File) -> Result): Result = withContext(Dispatchers.IO) {
        val target = File(folder(context).apply { mkdirs() }, "bg_${System.currentTimeMillis()}")
        val result = try {
            fetch(target)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to read the background picture", e)
            Result.NotAnImage
        }
        val sample = if (result == Result.Done) decodeSmall(target) else null
        if (sample == null) {
            target.delete()
            return@withContext if (result == Result.Done) Result.NotAnImage else result
        }
        val pixels = IntArray(sample.width * sample.height)
        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
        val seed = ImageColors.dominant(pixels)
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_FILE, target.name)
        MmkvManager.encodeSettings(AppConfig.PREF_BACKGROUND_SEED, seed?.toString().orEmpty())
        _state.update { it.copy(file = target, seed = seed) }
        keepOnly(context, target.name)
        Result.Done
    }

    /** Null when the file is not a picture this phone can show. */
    private fun decodeSmall(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 96) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    }

    private fun keepOnly(context: Context, name: String?) {
        folder(context).listFiles()?.filter { it.name != name }?.forEach { it.delete() }
    }

    private fun folder(context: Context) = File(context.filesDir, FOLDER)
}
