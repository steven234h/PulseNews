package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.network.NetworkClientFactory
import com.pulse.news.data.network.fetchUtf8WithTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Zero-key Bing News RSS adapter.
 * Uses uppercase `format=RSS` on `www.bing.com` with Desktop User-Agent and decodes
 * `apiclick.aspx?...&url=...` into real publisher URLs + `News:Image` thumbnails.
 */
class BingNewsRssAdapter(
    private val okHttpClient: OkHttpClient,
    private val endpointBaseUrl: String = "https://www.bing.com/news/search"
) : NewsSourceAdapter {

    override val adapterName: String = "BingNewsRSS"

    override suspend fun fetchHot(): List<RawNewsItem> {
        return queryBingRss("World breaking news")
    }

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return emptyList()
        return queryBingRss(trimmed)
    }

    private suspend fun queryBingRss(query: String): List<RawNewsItem> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = "$endpointBaseUrl?q=$encodedQuery&format=RSS"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", NetworkClientFactory.DESKTOP_CHROME_USER_AGENT)
            .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
            .build()

        val xml = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 7_000L) ?: return emptyList()

        val entries = RssFeedXmlParser.parseRssItems(xml)
        return entries.mapNotNull { entry ->
            val publishedAt = RssFeedXmlParser.parseValidTimestamp(entry.pubDateRaw) ?: return@mapNotNull null
            val realUrl = decodeBingRedirectUrl(entry.link)
            val summary = RssFeedXmlParser.extractPlainSummary(entry.descriptionHtml)
            val thumb = normalizeBingImageUrl(entry.bingImage)
            val images = buildList {
                if (thumb != null) add(thumb)
                addAll(entry.mediaUrls)
            }.distinct()

            RawNewsItem(
                title = entry.title,
                summary = summary.ifBlank { entry.title },
                sourceName = entry.source.ifBlank { "Bing News" },
                publishedAtMillis = publishedAt,
                articleUrl = realUrl,
                rawCategories = entry.categories,
                imageUrls = images,
                sourceWeight = 1.05
            )
        }
    }

    internal fun decodeBingRedirectUrl(bingLink: String): String {
        if (!bingLink.contains("apiclick.aspx", ignoreCase = true)) return bingLink
        // HttpUrl.queryParameter already URL-decodes once; do not decode a second time
        val httpUrl = bingLink.toHttpUrlOrNull()
        val decodedParam = httpUrl?.queryParameter("url")?.trim()
        if (!decodedParam.isNullOrBlank() && decodedParam.startsWith("http")) {
            return decodedParam
        }
        val regexMatch = Regex("""[?&]url=([^&]+)""").find(bingLink)?.groupValues?.getOrNull(1)
        return if (!regexMatch.isNullOrBlank()) {
            runCatching { URLDecoder.decode(regexMatch, "UTF-8") }.getOrDefault(bingLink)
        } else {
            bingLink
        }
    }

    internal fun normalizeBingImageUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val httpsUrl = if (trimmed.startsWith("http://")) {
            trimmed.replaceFirst("http://", "https://")
        } else {
            trimmed
        }
        return if (httpsUrl.contains("bing.com/th") && !httpsUrl.contains("&w=")) {
            "$httpsUrl&w=700&h=391&c=14"
        } else {
            httpsUrl
        }
    }
}
