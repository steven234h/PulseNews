package com.pulse.news.ui.components

import java.net.URLEncoder

/**
 * Generates ordered image loading candidate URLs with automatic `wsrv.nl` WebP edge fallback
 * for oversized, rate-limited, or regionally blocked overseas image CDNs.
 */
internal object ImageUrlFallbackResolver {

    private val PROXY_FIRST_HOSTS = listOf(
        "static01.nyt.com",
        "cn.nytimes.com",
        "preview.redd.it",
        "external-preview.redd.it",
        "i.redd.it",
        "pbs.twimg.com",
        "media.wired.com"
    )

    fun buildCandidates(rawUrl: String, targetWidth: Int = 720): List<String> {
        val clean = rawUrl.trim().replace("&amp;", "&")
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return emptyList()
        }
        if (clean.contains("wsrv.nl/", ignoreCase = true)) {
            return listOf(clean)
        }

        val encoded = URLEncoder.encode(clean, "UTF-8")
        val proxyUrl = "https://wsrv.nl/?url=$encoded&w=$targetWidth&q=80&output=webp"

        val preferProxyFirst = PROXY_FIRST_HOSTS.any { host ->
            clean.contains(host, ignoreCase = true)
        } || clean.substringBefore('?').substringBefore('#').endsWith(".svg", ignoreCase = true)

        return if (preferProxyFirst) {
            listOf(proxyUrl, clean)
        } else {
            listOf(clean, proxyUrl)
        }
    }
}
