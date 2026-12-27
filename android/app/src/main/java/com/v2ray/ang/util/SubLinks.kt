package com.v2ray.ang.util

import java.net.URLDecoder

/** Finds the subscription links in what the user pasted: bare, inside a sentence, or wrapped for another app. */
object SubLinks {
    // Zero-width characters that come along when copying from web pages and chats.
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]")
    private val link = Regex("https?://[^\\s\"'<>`]+", RegexOption.IGNORE_CASE)
    private val scheme = Regex("^([a-z][a-z0-9+.-]*)://(.*)$", RegexOption.IGNORE_CASE)
    private val wrappedUrl = Regex("[?&](?:url|link|config)=([^&]+)", RegexOption.IGNORE_CASE)
    private val wrappedName = Regex("[?&](?:name|remarks?)=([^&#]+)", RegexOption.IGNORE_CASE)

    /** Links to a server, which may contain a web address of their own. */
    private val servers = setOf(
        "vmess", "vless", "trojan", "ss", "ssr", "socks", "socks4", "socks5", "wireguard", "hysteria", "hysteria2",
        "hy2", "tuic", "masque", "anytls", "v2rayn"
    )

    fun find(text: String?): List<String> {
        val clean = text.orEmpty().replace(invisible, "").trim()
        // A whole configuration names web addresses that are no subscriptions.
        if (clean.startsWith("{") || clean.startsWith("[")) return emptyList()
        return clean.lines().flatMap { inLine(it.trim()) }.filter { hasHost(it) }.distinct()
    }

    private fun inLine(line: String): List<String> {
        val (name, rest) = scheme.find(line)?.destructured ?: return bare(line)
        return when (name.lowercase()) {
            "http", "https" -> bare(line)
            in servers -> emptyList()
            else -> listOfNotNull(wrapped(rest))
        }
    }

    private fun bare(line: String): List<String> {
        // A name after # may have spaces, as long as the line is nothing but the link.
        val hash = line.indexOf('#')
        if (link.matchAt(line, 0)?.value?.length?.let { hash in 0..it } == true && link.findAll(line).count() == 1) {
            return listOf(line)
        }
        return link.findAll(line).map { it.value.trimEnd('.', ',', ';', ')', ']') }.toList()
    }

    /** clash://install-config?url=…, hiddify://import/https://…, sub://base64 and the like. */
    private fun wrapped(rest: String): String? {
        val inner = wrappedUrl.find(rest)?.groupValues?.get(1)
        val url = when {
            // An address written without encoding keeps its own parameters.
            inner != null && link.matchesAt(inner, 0) -> rest.substring(rest.indexOf(inner))
            inner != null -> decoded(inner)
            else -> link.find(rest)?.value ?: link.find(decoded(rest))?.value ?: Base64Util.decode(rest.substringBefore('#').substringBefore('?'))
        }.trim()
        if (!link.matchesAt(url, 0)) return null
        val name = wrappedName.find(rest)?.groupValues?.get(1)?.let(::decoded) ?: rest.substringAfter('#', "")
        return if (name.isBlank() || '#' in url) url else "$url#$name"
    }

    private fun decoded(text: String) = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)

    private fun hasHost(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?')
        .substringBefore('#').substringAfterLast('@').any { it.isLetterOrDigit() }
}
