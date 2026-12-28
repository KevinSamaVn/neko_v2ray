package com.v2ray.ang.handler

import com.v2ray.ang.util.Base64Util
import java.security.MessageDigest

/** Tells whether the VLESS servers behind a subscription link are still the same, without keeping them. */
object SubscriptionMark {
    /** The names and the order do not count: panels write what is left of a plan there. Null without any VLESS server. */
    fun of(text: String?): String? {
        val links = listOf(runCatching { Base64Util.decode(text) }.getOrNull(), text).firstNotNullOfOrNull { found ->
            found?.lines()?.map { it.trim() }?.filter { it.startsWith("vless://", ignoreCase = true) }?.ifEmpty { null }
        } ?: return null
        // REALITY's spider path may be drawn anew for every answer.
        val servers = links.map { it.substringBefore('#').replace(Regex("([?&])spx=[^&]*"), "$1") }.distinct().sorted()
        return MessageDigest.getInstance("SHA-256").digest(servers.joinToString("\n").toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}
