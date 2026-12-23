package com.v2ray.ang.util

import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** Finds out where a site keeps its icon. No Android types, so plain JVM tests cover it. */
object SiteIcons {
    private val LINK_TAG = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("""([a-zA-Z-]+)\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val IP = Regex("""[\d.]+|.*:.*""")

    /** Second-level names under which countries hand out domains, as in example.com.vn. */
    private val SHARED_SECOND = setOf("com", "net", "org", "edu", "gov", "co", "ac", "io", "name", "info", "id", "biz")

    /** The host of an http(s) link, or "" when there is none. */
    fun hostOf(link: String?): String {
        val uri = runCatching { URI(link.orEmpty().trim()) }.getOrNull() ?: return ""
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return ""
        return uri.host?.lowercase(Locale.ROOT).orEmpty()
    }

    /** The host itself and then the site it belongs to: links often live on a bare "sub." host. */
    fun sites(host: String): List<String> {
        if (IP.matches(host)) return listOf(host)
        val labels = host.split('.')
        val keep = if (labels.size > 2 && labels.last().length == 2 && labels[labels.size - 2] in SHARED_SECOND) 3 else 2
        return listOf(host, labels.takeLast(keep).joinToString(".")).distinct()
    }

    /** Icon links to try, best first. Vector icons are left out because Android cannot decode them. */
    fun candidates(site: String, page: String): List<String> {
        val base = URI("https://$site/")
        val declared = LINK_TAG.findAll(page.take(200_000)).mapNotNull { tag ->
            val attributes = ATTRIBUTE.findAll(tag.value).associate { m ->
                m.groupValues[1].lowercase(Locale.ROOT) to (3..5).map { m.groupValues[it] }.firstOrNull { it.isNotEmpty() }.orEmpty()
            }
            val rel = attributes["rel"].orEmpty().lowercase(Locale.ROOT)
            val href = attributes["href"].orEmpty().replace("&amp;", "&")
            if ("icon" !in rel || "mask" in rel || href.isEmpty() || href.startsWith("data:")) return@mapNotNull null
            if (href.substringBefore('?').endsWith(".svg", ignoreCase = true)) return@mapNotNull null
            val link = runCatching { base.resolve(href.trim()).toString() }.getOrNull()?.takeIf { it.startsWith("https://") }
            link?.let { (if ("apple" in rel) 0 else 1) to it }
        }.sortedBy { it.first }.map { it.second }.toList()
        return (declared + "https://$site/favicon.ico").distinct().take(5)
    }

    fun fileName(host: String): String =
        MessageDigest.getInstance("SHA-256").digest(host.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
}
