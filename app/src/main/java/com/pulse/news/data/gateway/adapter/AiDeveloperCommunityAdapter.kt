package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.data.network.fetchUtf8WithTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Serializable
internal data class HnSearchResponse(
    val hits: List<HnHitDto> = emptyList()
)

@Serializable
internal data class HnHitDto(
    val title: String? = null,
    val url: String? = null,
    @SerialName("objectID") val objectId: String = "",
    @SerialName("created_at_i") val createdAtSeconds: Long = 0L,
    val points: Int = 0,
    @SerialName("num_comments") val numComments: Int = 0
)

@Serializable
internal data class RedditListingResponse(
    val data: RedditListingData? = null
)

@Serializable
internal data class RedditListingData(
    val children: List<RedditChildWrapper> = emptyList()
)

@Serializable
internal data class RedditChildWrapper(
    val data: RedditPostDto? = null
)

@Serializable
internal data class RedditPostDto(
    val title: String = "",
    val selftext: String = "",
    val url: String = "",
    val permalink: String = "",
    @SerialName("created_utc") val createdUtcSeconds: Double = 0.0,
    val subreddit: String = "",
    val score: Int = 0,
    val preview: RedditPreviewDto? = null
)

@Serializable
internal data class RedditPreviewDto(
    val images: List<RedditPreviewImageDto> = emptyList()
)

@Serializable
internal data class RedditPreviewImageDto(
    val source: RedditImageSourceDto? = null
)

@Serializable
internal data class RedditImageSourceDto(
    val url: String = ""
)

@Serializable
internal data class GitHubSearchResponse(
    val items: List<GitHubRepoDto> = emptyList()
)

@Serializable
internal data class GitHubRepoDto(
    @SerialName("full_name") val fullName: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val description: String? = null,
    val language: String? = null,
    @SerialName("stargazers_count") val stars: Int = 0,
    @SerialName("pushed_at") val pushedAt: String = ""
)

@Serializable
internal data class HuggingFacePaperEntry(
    val title: String = "",
    val summary: String = "",
    val thumbnail: String? = null,
    val publishedAt: String = "",
    val paper: HuggingFacePaperDetail? = null
)

@Serializable
internal data class HuggingFacePaperDetail(
    val id: String = "",
    val title: String = "",
    val summary: String = "",
    @SerialName("ai_summary") val aiSummary: String? = null,
    val upvotes: Int = 0
)

/**
 * Developer & AI community adapter covering:
 * - Hacker News (Algolia Official JSON API)
 * - Reddit (`old.reddit.com` JSON API)
 * - GitHub Trending (HTML Trending + GitHub Search REST API)
 * - Hugging Face Daily Papers (Official JSON API)
 * - X (Twitter) 30-day dynamic keyword search
 */
class AiDeveloperCommunityAdapter(
    private val okHttpClient: OkHttpClient,
    private val hnBaseUrl: String = "https://hn.algolia.com/api/v1",
    private val redditBaseUrl: String = "https://old.reddit.com",
    private val githubBaseUrl: String = "https://github.com",
    private val githubApiBaseUrl: String = "https://api.github.com",
    private val huggingFaceApiBaseUrl: String = "https://huggingface.co/api",
    private val googleNewsBaseUrl: String = "https://news.google.com"
) : NewsSourceAdapter {

    override val adapterName: String = "AiDevCommunity"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchHot(): List<RawNewsItem> = withContext(Dispatchers.IO) {
        supervisorScope {
            listOf(
                async { fetchHackerNewsHot() },
                async { fetchRedditSubredditHot("LocalLLaMA") },
                async { fetchRedditSubredditHot("artificial") },
                async { fetchGitHubTrendingHot() },
                async { fetchHuggingFacePapersHot() }
            ).awaitAll().flatten()
        }
    }

    fun streamCommunityFeeds(): Flow<List<RawNewsItem>> = channelFlow {
        supervisorScope {
            val tasks: List<suspend () -> List<RawNewsItem>> = listOf(
                ::fetchHuggingFacePapersHot,
                ::fetchHackerNewsHot,
                ::fetchGitHubTrendingHot,
                { fetchRedditSubredditHot("LocalLLaMA") },
                { fetchRedditSubredditHot("artificial") }
            )
            for (task in tasks) {
                launch(Dispatchers.IO) {
                    val items = runCatching { task() }.getOrDefault(emptyList())
                    if (items.isNotEmpty()) {
                        send(items)
                    }
                }
            }
        }
    }

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> = withContext(Dispatchers.IO) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return@withContext emptyList()

        supervisorScope {
            listOf(
                async { searchHackerNews(clean) },
                async { searchReddit(clean) },
                async { searchGitHubRepos(clean) },
                async { searchHuggingFacePapers(clean) },
                async { searchXTwitterViaGoogle(clean) }
            ).awaitAll().flatten()
        }
    }

    internal suspend fun fetchHackerNewsHot(): List<RawNewsItem> {
        val url = "$hnBaseUrl/search_by_date?query=AI+OR+LLM+OR+OpenAI+OR+Anthropic+OR+DeepSeek+OR+Qwen&tags=story&numericFilters=points>15&hitsPerPage=8"
        return parseHackerNewsUrl(url)
    }

    private suspend fun searchHackerNews(keyword: String): List<RawNewsItem> {
        val thirtyDaysAgoSec = (System.currentTimeMillis() - NewsDateParser.THIRTY_DAYS_MILLIS) / 1000L
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "$hnBaseUrl/search?query=$encoded&tags=story&numericFilters=created_at_i>$thirtyDaysAgoSec&hitsPerPage=10"
        return parseHackerNewsUrl(url)
    }

    private suspend fun parseHackerNewsUrl(url: String): List<RawNewsItem> {
        val body = okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(url).build(), timeoutMs = 5_500L)
            ?: return emptyList()
        val parsed = runCatching { json.decodeFromString<HnSearchResponse>(body) }.getOrNull() ?: return emptyList()

        return parsed.hits.mapNotNull { hit ->
            val title = hit.title?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val targetUrl = hit.url?.trim()?.takeIf { it.startsWith("http") }
                ?: "https://news.ycombinator.com/item?id=${hit.objectId}"
            val ts = if (hit.createdAtSeconds > 0L) hit.createdAtSeconds * 1000L else return@mapNotNull null

            RawNewsItem(
                title = title,
                summary = "Hacker News 热门讨论（${hit.points} 赞 · ${hit.numComments} 条评论）：$title",
                sourceName = "Hacker News",
                publishedAtMillis = ts,
                articleUrl = targetUrl,
                rawCategories = listOf("AI", "Technology", "Hacker News"),
                sourceWeight = 1.2
            )
        }
    }

    internal suspend fun fetchRedditSubredditHot(subreddit: String): List<RawNewsItem> {
        val url = "$redditBaseUrl/r/$subreddit/hot.json?limit=8"
        return parseRedditJsonUrl(url, defaultSubreddit = subreddit)
    }

    private suspend fun searchReddit(keyword: String): List<RawNewsItem> {
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "$redditBaseUrl/search.json?q=$encoded&sort=relevance&t=month&limit=8"
        return parseRedditJsonUrl(url, defaultSubreddit = "AI")
    }

    private suspend fun parseRedditJsonUrl(url: String, defaultSubreddit: String): List<RawNewsItem> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        val body = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 5_500L) ?: return emptyList()
        val parsed = runCatching { json.decodeFromString<RedditListingResponse>(body) }.getOrNull() ?: return emptyList()

        return parsed.data?.children.orEmpty().mapNotNull { wrapper ->
            val post = wrapper.data ?: return@mapNotNull null
            val title = post.title.trim()
            if (title.isBlank() || post.createdUtcSeconds <= 0.0) return@mapNotNull null
            val articleUrl = if (post.permalink.startsWith("/")) {
                "$redditBaseUrl${post.permalink}"
            } else {
                post.url.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            }
            val previewImage = post.preview?.images?.firstOrNull()?.source?.url
                ?.replace("&amp;", "&")
                ?.takeIf { it.startsWith("http") }
            val sub = post.subreddit.ifBlank { defaultSubreddit }
            val summaryText = post.selftext
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(160)
                .ifBlank { "Reddit r/$sub 热议（${post.score} 热度）：$title" }

            RawNewsItem(
                title = title,
                summary = summaryText,
                sourceName = "Reddit r/$sub",
                publishedAtMillis = (post.createdUtcSeconds * 1000.0).toLong(),
                articleUrl = articleUrl,
                rawCategories = listOf("AI", "Technology", sub),
                imageUrls = listOfNotNull(previewImage),
                sourceWeight = 1.15
            )
        }
    }

    internal suspend fun fetchGitHubTrendingHot(): List<RawNewsItem> {
        val url = "$githubBaseUrl/trending?since=daily"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/html")
            .build()
        val html = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 6_000L) ?: return emptyList()
        val doc = Jsoup.parse(html, githubBaseUrl)
        val rows = doc.select("article.Box-row")
        if (rows.isEmpty()) return emptyList()

        val now = System.currentTimeMillis()
        return rows.take(8).mapIndexedNotNull { idx, row ->
            val linkEl = row.selectFirst("h2 a") ?: return@mapIndexedNotNull null
            val href = linkEl.attr("href").trim().trimStart('/')
            if (!href.contains("/")) return@mapIndexedNotNull null
            val repoName = href.replace(Regex("""\s+"""), "")
            val desc = row.selectFirst("p")?.text()?.trim().orEmpty()
            val lang = row.selectFirst("[itemprop=programmingLanguage]")?.text()?.trim().orEmpty()
            val starsToday = row.select("span.d-inline-block.float-sm-right").text().trim()
            val summary = buildString {
                if (desc.isNotBlank()) append(desc) else append("GitHub 今日趋势开源项目 $repoName")
                if (lang.isNotBlank() || starsToday.isNotBlank()) {
                    append("（")
                    if (lang.isNotBlank()) append(lang)
                    if (lang.isNotBlank() && starsToday.isNotBlank()) append(" · ")
                    if (starsToday.isNotBlank()) append(starsToday)
                    append("）")
                }
            }

            RawNewsItem(
                title = "GitHub 热榜项目 $repoName：${desc.ifBlank { "今日开源飙升" }}",
                summary = summary,
                sourceName = "GitHub Trending",
                publishedAtMillis = now - idx * 120_000L,
                articleUrl = "$githubBaseUrl/$repoName",
                rawCategories = listOf("AI", "Technology", "GitHub"),
                imageUrls = listOf("https://opengraph.githubassets.com/1/$repoName"),
                sourceWeight = 1.25
            )
        }
    }

    private suspend fun searchGitHubRepos(keyword: String): List<RawNewsItem> {
        val sinceDate = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC)
            .format(Instant.now().minus(30, ChronoUnit.DAYS))
        val encoded = URLEncoder.encode("$keyword pushed:>=$sinceDate", "UTF-8")
        val url = "$githubApiBaseUrl/search/repositories?q=$encoded&sort=stars&order=desc&per_page=8"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 5_500L) ?: return emptyList()
        val parsed = runCatching { json.decodeFromString<GitHubSearchResponse>(body) }.getOrNull() ?: return emptyList()

        return parsed.items.mapNotNull { repo ->
            if (repo.fullName.isBlank() || !repo.htmlUrl.startsWith("http")) return@mapNotNull null
            val ts = NewsDateParser.parseToMillis(repo.pushedAt) ?: System.currentTimeMillis()
            val desc = repo.description?.trim().orEmpty()
            RawNewsItem(
                title = "GitHub 热门仓库 ${repo.fullName}（${repo.stars}★）：${desc.ifBlank { "开源项目" }}",
                summary = "${desc.ifBlank { repo.fullName }}（${repo.language ?: "Open Source"} · ${repo.stars} Stars）",
                sourceName = "GitHub Trending",
                publishedAtMillis = ts,
                articleUrl = repo.htmlUrl,
                rawCategories = listOf("AI", "Technology", "GitHub"),
                imageUrls = listOf("https://opengraph.githubassets.com/1/${repo.fullName}"),
                sourceWeight = 1.15
            )
        }
    }

    internal suspend fun fetchHuggingFacePapersHot(): List<RawNewsItem> {
        val url = "$huggingFaceApiBaseUrl/daily_papers?limit=8"
        val body = okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(url).build(), timeoutMs = 5_500L)
            ?: return emptyList()
        val entries = runCatching { json.decodeFromString<List<HuggingFacePaperEntry>>(body) }.getOrNull()
            ?: return emptyList()

        return entries.mapNotNull { item ->
            val title = item.title.ifBlank { item.paper?.title.orEmpty() }.trim()
            val paperId = item.paper?.id?.trim().orEmpty()
            if (title.isBlank() || paperId.isBlank()) return@mapNotNull null
            val ts = NewsDateParser.parseToMillis(item.publishedAt) ?: System.currentTimeMillis()
            val summary = (item.paper?.aiSummary?.takeIf { it.isNotBlank() } ?: item.summary.ifBlank { item.paper?.summary.orEmpty() })
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(180)
                .ifBlank { "Hugging Face Daily Papers 精选前沿 AI 论文：$title" }

            RawNewsItem(
                title = title,
                summary = summary,
                sourceName = "Hugging Face",
                publishedAtMillis = ts,
                articleUrl = "https://huggingface.co/papers/$paperId",
                rawCategories = listOf("AI", "Technology", "Research"),
                imageUrls = listOfNotNull(item.thumbnail?.takeIf { it.startsWith("http") }),
                sourceWeight = 1.25
            )
        }
    }

    private suspend fun searchHuggingFacePapers(keyword: String): List<RawNewsItem> {
        val tokens = keyword.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return fetchHuggingFacePapersHot().filter { item ->
            val hay = "${item.title} ${item.summary}".lowercase()
            tokens.any { hay.contains(it) }
        }
    }

    private suspend fun searchXTwitterViaGoogle(keyword: String): List<RawNewsItem> {
        val encoded = URLEncoder.encode("(site:x.com OR site:twitter.com) $keyword when:30d", "UTF-8")
        val url = "$googleNewsBaseUrl/rss/search?q=$encoded&hl=en-US&gl=US&ceid=US:en"
        val xml = okHttpClient.fetchUtf8WithTimeout(Request.Builder().url(url).build(), timeoutMs = 5_500L)
            ?: return emptyList()

        return RssFeedXmlParser.parseRssItems(xml).take(8).mapNotNull { entry ->
            val ts = RssFeedXmlParser.parseValidTimestamp(entry.pubDateRaw) ?: return@mapNotNull null
            val cleanTitle = entry.title.substringBeforeLast(" - ").trim().ifBlank { entry.title }
            RawNewsItem(
                title = cleanTitle,
                summary = "X (Twitter) 实时动态：$cleanTitle",
                sourceName = "X (Twitter)",
                publishedAtMillis = ts,
                articleUrl = entry.link,
                rawCategories = listOf("AI", "Social"),
                sourceWeight = 1.15
            )
        }
    }
}
