package com.v2ray.ang.handler

import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.PortalAnswer
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/** Talks to the sign-in service of you.nekovpn.org. */
object NekoPortal {
    private const val MAX_PICTURE = 4L shl 20

    enum class Kind { Ok, NeedOtp, SignedOut, Refused, Unreachable }

    /** [answer] carries the reason of the portal when it refused. */
    class Reply(val kind: Kind, val answer: PortalAnswer = PortalAnswer(), val code: Int = 0)

    /** Goes through the running VPN first, since a phone may reach the portal only that way. */
    fun ask(path: String, token: String? = null, body: Map<String, String>? = null): Reply =
        call(path, token, body) { read(it.code, it.body.string()) } ?: Reply(Kind.Unreachable)

    /** The picture the user chose on the website, or null. */
    fun picture(token: String): ByteArray? = call("avatar", token, null) { reply ->
        reply.body.takeIf { reply.code == 200 && it.contentLength() <= MAX_PICTURE }?.bytes()
    }

    private fun <T> call(path: String, token: String?, body: Map<String, String>?, read: (Response) -> T): T? {
        val request = Request.Builder()
            .url("${BuildConfig.PORTAL_URL}/api/app/$path")
            .header("X-Requested-With", "neko-portal")
            .header("User-Agent", "NekoV2ray-Android")
            .apply {
                if (token != null) header("Authorization", "Bearer $token")
                if (body != null) post(JsonUtil.toJson(body).toRequestBody("application/json".toMediaType()))
            }
            .build()
        for (port in listOf(SettingsManager.getHttpPort(), 0).distinct()) {
            // Redirects are not followed: they could carry the password or the token elsewhere.
            val client = HttpUtil.buildOkHttpClient(
                15000, port, SettingsManager.getSocksUsername(), SettingsManager.getSocksPassword(), followRedirects = false
            )
            try {
                client.newCall(request).execute().use { return read(it) }
            } catch (_: IOException) {
                // The next way, or none.
            }
        }
        return null
    }

    internal fun read(code: Int, text: String): Reply {
        // A maintenance page or a page of the mobile network is no answer of the portal.
        val answer = text.trimStart().takeIf { it.startsWith("{") }
            ?.let { runCatching { JsonUtil.fromJson(it, PortalAnswer::class.java) }.getOrNull() }
            ?: return Reply(Kind.Unreachable, code = code)
        return when {
            code == 200 -> Reply(Kind.Ok, answer)
            answer.need_otp -> Reply(Kind.NeedOtp, answer)
            answer.login -> Reply(Kind.SignedOut, answer)
            !answer.error.isNullOrBlank() -> Reply(Kind.Refused, answer)
            else -> Reply(Kind.Unreachable, code = code)
        }
    }
}
