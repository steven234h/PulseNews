package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.domain.model.OptionalApiKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.time.temporal.ChronoUnit

@Serializable
internal data class NewsApiResponse(val articles: List<NewsApiArticle> = emptyList())

@Serializable
internal data class NewsApiArticle(
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val urlToImage: String? = null,
    val publishedAt: String? = null,
    val source: NewsApiSource? = null
)

@Serializable
internal data class NewsApiSource(val name: String? = null)

@Serializable
internal data class GNewsResponse(val articles: List<GNewsArticle> = emptyList())

@Serializable
internal data class GNewsArticle(
    val title: String = "",
    val description: String = "",
    val url: String = "",
    val image: String? = null,
    val publishedAt: String = "",
    val source: GNewsSource? = null
)

@Serializable
internal data class GNewsSource(val name: String? = null)

@Serializable
internal data class TavilyRequest(
    val api_key: String,
    val query: String,
    val topic: String = "news",
    val days: Int = 30,
    val max_results: Int = 10
)

@Serializable
internal data class TavilyResponse(val results: List<TavilyResult> = emptyList())

@Serializable
internal data class TavilyResult(
    val title: String = "",
    val url: String = "",
    val content: String = "",
    val published_date: String? = null
)

/**
 * Optional enhanced search adapter activated ONLY when the user configures
 * NewsAPI / GNews / Tavily keys in Settings. Zero impact when keys are blank.
 */
class OptionalApiKeySearchAdapter(
    private val okHttpClient: OkHttpClient,
    private val keysFlow: Flow<OptionalApiKeys>
) : NewsSourceAdapter {

    override val adapterName: String = "OptionalUserKeys"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchHot(): List<RawNewsItem> = emptyList()

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> = withContext(Dispatchers.IO) {
        val keys = runCatching { keysFlow.first() }.getOrNull() ?: return@withContext emptyList()
        if (!keys.hasAnyKey || keyword.isBlank()) return@withContext emptyList()

        supervisorScope {
            val tasks = buildList {
                if (keys.newsApiKey.isNotBlank()) add(async { queryNewsApi(keyword, keys.newsApiKey.trim()) })
                if (keys.gNewsToken.isNotBlank()) add(async { queryGNews(keyword, keys.gNewsToken.trim()) })
                if (keys.tavilyApiKey.isNotBlank()) add(async { queryTavily(keyword, keys.tavilyApiKey.trim()) })
            }
            tasks.awaitAll().flatten()
        }
    }

    private fun queryNewsApi(keyword: String, apiKey: String): List<RawNewsItem> {
        val fromIso = Instant.now().minus(30, ChronoUnit.DAYS).toString().substring(0, 10)
        val q = URLEncoder.encode(keyword, "UTF-8")
        val url = "https://newsapi.org/v2/everything?q=$q&from=$fromIso&sortBy=publishedAt&pageSize=15"
        val req = Request.Builder().url(url).header("X-Api-Key", apiKey).build()
        val body = runCatching {
            okHttpClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull() ?: return emptyList()

        val resp = runCatching { json.decodeFromString<NewsApiResponse>(body) }.getOrNull() ?: return emptyList()
        return resp.articles.mapNotNull { a ->
            val title = a.title?.trim()?.takeIf { it.isNotBlank() && it != "[Removed]" } ?: return@mapNotNull null
            val link = a.url?.trim()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val ts = NewsDateParser.parseToMillis(a.publishedAt) ?: return@mapNotNull null
            RawNewsItem(
                title = title,
                summary = a.description?.trim().orEmpty().ifBlank { title },
                sourceName = a.source?.name?.trim().orEmpty().ifBlank { "NewsAPI" },
                publishedAtMillis = ts,
                articleUrl = link,
                imageUrls = listOfNotNull(a.urlToImage?.takeIf { it.startsWith("http") }),
                sourceWeight = 1.2
            )
        }
    }

    private fun queryGNews(keyword: String, token: String): List<RawNewsItem> {
        val fromIso = Instant.now().minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString()
        val q = URLEncoder.encode(keyword, "UTF-8")
        val url = "https://gnews.io/api/v4/search?q=$q&from=$fromIso&max=10&token=${URLEncoder.encode(token, "UTF-8")}"
        val req = Request.Builder().url(url).build()
        val body = runCatching {
            okHttpClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull() ?: return emptyList()

        val resp = runCatching { json.decodeFromString<GNewsResponse>(body) }.getOrNull() ?: return emptyList()
        return resp.articles.mapNotNull { a ->
            if (a.title.isBlank() || !a.url.startsWith("http")) return@mapNotNull null
            val ts = NewsDateParser.parseToMillis(a.publishedAt) ?: return@mapNotNull null
            RawNewsItem(
                title = a.title.trim(),
                summary = a.description.trim().ifBlank { a.title },
                sourceName = a.source?.name?.trim().orEmpty().ifBlank { "GNews" },
                publishedAtMillis = ts,
                articleUrl = a.url.trim(),
                imageUrls = listOfNotNull(a.image?.takeIf { it.startsWith("http") }),
                sourceWeight = 1.2
            )
        }
    }

    private fun queryTavily(keyword: String, apiKey: String): List<RawNewsItem> {
        val payload = json.encodeToString(TavilyRequest.serializer(), TavilyRequest(api_key = apiKey, query = keyword))
        val req = Request.Builder()
            .url("https://api.tavily.com/search")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val body = runCatching {
            okHttpClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull() ?: return emptyList()

        val resp = runCatching { json.decodeFromString<TavilyResponse>(body) }.getOrNull() ?: return emptyList()
        return resp.results.mapNotNull { r ->
            if (r.title.isBlank() || !r.url.startsWith("http")) return@mapNotNull null
            val ts = NewsDateParser.parseToMillis(r.published_date) ?: System.currentTimeMillis()
            RawNewsItem(
                title = r.title.trim(),
                summary = r.content.trim().take(180),
                sourceName = "Tavily 全网",
                publishedAtMillis = ts,
                articleUrl = r.url.trim(),
                sourceWeight = 1.2
            )
        }
    }
}
