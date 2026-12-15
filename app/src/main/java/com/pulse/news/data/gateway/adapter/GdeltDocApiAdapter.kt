package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.data.network.fetchUtf8WithTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

@Serializable
internal data class GdeltDocResponse(
    val articles: List<GdeltArticleDto> = emptyList()
)

@Serializable
internal data class GdeltArticleDto(
    val url: String = "",
    val title: String = "",
    @SerialName("seendate") val seenDate: String = "",
    @SerialName("socialimage") val socialImage: String = "",
    val domain: String = "",
    val language: String = ""
)

/**
 * Zero-key GDELT 2.0 Doc JSON API adapter (`timespan=1m&mode=artlist&format=json`).
 * Uses cancellable OkHttp async call with a short 2.5s timeout so blocked/slow regions never stall fast sources.
 */
class GdeltDocApiAdapter(
    private val okHttpClient: OkHttpClient,
    private val endpointBaseUrl: String = "https://api.gdeltproject.org/api/v2/doc/doc",
    private val timeoutMs: Long = 2_500L
) : NewsSourceAdapter {

    override val adapterName: String = "GDELT2"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchHot(): List<RawNewsItem> {
        return queryGdelt("world OR AI OR economy sourcelang:eng")
    }

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return emptyList()
        return queryGdelt(trimmed)
    }

    private suspend fun queryGdelt(query: String): List<RawNewsItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$endpointBaseUrl?query=$encoded&timespan=1m&mode=artlist&maxrecords=25&format=json"
        val request = Request.Builder().url(url).build()

        val rawBody = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = timeoutMs)
            ?: return emptyList()

        val parsed = runCatching { json.decodeFromString<GdeltDocResponse>(rawBody) }.getOrNull()
            ?: return emptyList()

        return parsed.articles.mapNotNull { dto ->
            val title = dto.title.trim()
            val articleUrl = dto.url.trim()
            if (title.isBlank() || !articleUrl.startsWith("http")) return@mapNotNull null
            val publishedAt = NewsDateParser.parseToMillis(dto.seenDate) ?: return@mapNotNull null
            val images = listOfNotNull(
                dto.socialImage.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            )
            RawNewsItem(
                title = title,
                summary = "${dto.domain.ifBlank { "GDELT" }} Global Report: $title",
                sourceName = dto.domain.ifBlank { "GDELT Global" },
                publishedAtMillis = publishedAt,
                articleUrl = articleUrl,
                rawCategories = if (dto.language.isNotBlank()) listOf(dto.language) else emptyList(),
                imageUrls = images,
                sourceWeight = 0.9
            )
        }
    }
}
