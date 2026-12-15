package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.network.fetchUtf8WithTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Base64

/**
 * Zero-key Google News RSS adapter targeting US/Global International editions (`gl=US`).
 * Fetches both Global Chinese World Headlines and Global English Headlines concurrently.
 */
class GoogleNewsRssAdapter(
    private val okHttpClient: OkHttpClient,
    private val baseUrl: String = "https://news.google.com/"
) : NewsSourceAdapter {

    override val adapterName: String = "GoogleNewsRSS"

    override suspend fun fetchHot(): List<RawNewsItem> = withContext(Dispatchers.IO) {
        val base = baseUrl.trimEnd('/')
        val zhWorldUrl = "$base/rss/headlines/section/topic/WORLD?hl=zh-CN&gl=US&ceid=US:zh-Hans"
        val enUsUrl = "$base/rss?hl=en-US&gl=US&ceid=US:en"

        supervisorScope {
            val zhTask = async {
                okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(zhWorldUrl).build(), timeoutMs = 6_500L)
                    ?.let(::mapXmlToRawItems)
                    .orEmpty()
            }
            val enTask = async {
                okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(enUsUrl).build(), timeoutMs = 6_500L)
                    ?.let(::mapXmlToRawItems)
                    .orEmpty()
            }
            listOf(zhTask, enTask).awaitAll().flatten()
        }
    }

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hasCjk = cjkRegex.containsMatchIn(trimmed)
        val (hl, gl, ceid) = if (hasCjk) {
            Triple("zh-CN", "US", "US:zh-Hans")
        } else {
            Triple("en-US", "US", "US:en")
        }

        val encodedQuery = URLEncoder.encode("$trimmed when:30d", "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/rss/search?q=$encodedQuery&hl=$hl&gl=$gl&ceid=$ceid"
        val xml = okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(url).build(), timeoutMs = 6_500L)
            ?: return emptyList()
        return mapXmlToRawItems(xml)
    }

    private fun mapXmlToRawItems(xml: String): List<RawNewsItem> {
        val entries = RssFeedXmlParser.parseRssItems(xml)
        return entries.take(20).mapNotNull { entry ->
            val publishedAt = RssFeedXmlParser.parseValidTimestamp(entry.pubDateRaw) ?: return@mapNotNull null
            val (cleanTitle, parsedSource) = splitTitleAndSource(entry.title, entry.source)
            val summary = RssFeedXmlParser.extractPlainSummary(entry.descriptionHtml)
                .let { if (it == cleanTitle || it.startsWith(cleanTitle)) "" else it }
            val resolvedUrl = tryDecodeLegacyGoogleArticleUrl(entry.link) ?: entry.link

            RawNewsItem(
                title = cleanTitle,
                summary = summary.ifBlank { "${parsedSource.ifBlank { "Google News" }}: $cleanTitle" },
                sourceName = parsedSource.ifBlank { "Google News" },
                publishedAtMillis = publishedAt,
                articleUrl = resolvedUrl,
                rawCategories = entry.categories,
                imageUrls = entry.mediaUrls + RssFeedXmlParser.extractImagesFromHtmlFragment(entry.descriptionHtml),
                sourceWeight = 1.0
            )
        }
    }

    internal fun splitTitleAndSource(rawTitle: String, explicitSource: String): Pair<String, String> {
        val lastDash = rawTitle.lastIndexOf(" - ")
        return if (lastDash > 4 && lastDash < rawTitle.length - 3) {
            val titlePart = rawTitle.substring(0, lastDash).trim()
            val tailSource = rawTitle.substring(lastDash + 3).trim()
            titlePart to explicitSource.ifBlank { tailSource }
        } else {
            rawTitle to explicitSource
        }
    }

    internal fun tryDecodeLegacyGoogleArticleUrl(googleUrl: String): String? {
        if (!googleUrl.contains("/rss/articles/")) return null
        val token = googleUrl.substringAfter("/rss/articles/").substringBefore("?")
        if (!token.startsWith("CBMi")) return null
        return runCatching {
            val decoded = Base64.getUrlDecoder().decode(token)
            val ascii = String(decoded, Charsets.UTF_8)
            val match = Regex("""https?://[^\u0000-\u001F\s"'<>]+""").find(ascii)?.value
            match?.takeIf { !it.contains("news.google.com") }
        }.getOrNull()
    }

    private companion object {
        val cjkRegex = Regex("""[\u4E00-\u9FFF]""")
    }
}
