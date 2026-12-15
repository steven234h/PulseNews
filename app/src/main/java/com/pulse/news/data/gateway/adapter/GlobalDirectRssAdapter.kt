package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.network.fetchUtf8WithTimeout
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Direct international AI media, official AI lab blogs, X (Twitter) curated RSS,
 * Hugging Face Blog, and global world/finance feeds (including official Chinese editions).
 */
class GlobalDirectRssAdapter(
    private val okHttpClient: OkHttpClient,
    private val feeds: List<FeedEndpoint> = defaultGlobalFeeds
) : NewsSourceAdapter {

    data class FeedEndpoint(
        val url: String,
        val sourceName: String,
        val defaultCategory: String,
        val weight: Double = 1.1,
        val stripTrailingDashSource: Boolean = false
    )

    override val adapterName: String = "GlobalDirectRSS"
    private val feedSemaphore = Semaphore(12)

    override suspend fun fetchHot(): List<RawNewsItem> = withContext(Dispatchers.IO) {
        supervisorScope {
            feeds.map { endpoint ->
                async { fetchSingleFeed(endpoint) }
            }.awaitAll().flatten()
        }
    }

    /**
     * Streams each individual feed immediately as it responds so fast Chinese & AI feeds
     * appear within ~0.5–1.5s.
     */
    fun streamHotFeeds(): Flow<List<RawNewsItem>> = channelFlow {
        supervisorScope {
            feeds.forEach { endpoint ->
                launch(Dispatchers.IO) {
                    val items = fetchSingleFeed(endpoint)
                    if (items.isNotEmpty()) {
                        send(items)
                    }
                }
            }
        }
    }

    override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> = withContext(Dispatchers.IO) {
        val tokens = keyword.trim()
            .lowercase()
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@withContext emptyList()

        fetchHot().filter { item ->
            val haystack = "${item.title} ${item.summary} ${item.sourceName} ${item.rawCategories.joinToString(" ")}".lowercase()
            tokens.any { token -> haystack.contains(token) }
        }
    }

    private suspend fun fetchSingleFeed(endpoint: FeedEndpoint): List<RawNewsItem> = feedSemaphore.withPermit {
        val request = Request.Builder()
            .url(endpoint.url)
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
            .build()

        val xml = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 3_800L) ?: return@withPermit emptyList()
        return@withPermit RssFeedXmlParser.parseRssItems(xml)
            .take(MAX_ITEMS_PER_FEED)
            .mapNotNull { entry ->
                val publishedAt = RssFeedXmlParser.parseValidTimestamp(entry.pubDateRaw) ?: return@mapNotNull null
                val cleanTitle = if (endpoint.stripTrailingDashSource) {
                    stripTrailingSource(entry.title)
                } else {
                    entry.title
                }
                val images = (entry.mediaUrls + RssFeedXmlParser.extractImagesFromHtmlFragment(entry.descriptionHtml))
                    .distinct()
                val enclosureIsVideo = entry.enclosureType?.startsWith("video/", ignoreCase = true) == true ||
                    (entry.enclosureUrl?.let { NewsMedia.isDirectVideoUrl(it) } == true)
                val isWebVideoPage = !enclosureIsVideo && entry.link.contains("/video/", ignoreCase = true)
                val videoUrl = when {
                    enclosureIsVideo -> entry.enclosureUrl
                    isWebVideoPage -> entry.link
                    else -> null
                }

                RawNewsItem(
                    title = cleanTitle,
                    summary = RssFeedXmlParser.extractPlainSummary(entry.descriptionHtml).ifBlank { cleanTitle },
                    sourceName = endpoint.sourceName,
                    publishedAtMillis = publishedAt,
                    articleUrl = entry.link,
                    rawCategories = (entry.categories + endpoint.defaultCategory).distinct(),
                    imageUrls = images,
                    videoUrl = videoUrl,
                    isDirectVideo = enclosureIsVideo,
                    durationLabel = if (videoUrl != null) "国际视频" else null,
                    sourceWeight = endpoint.weight
                )
            }
    }

    private fun stripTrailingSource(rawTitle: String): String {
        val idx = rawTitle.lastIndexOf(" - ")
        return if (idx > 6 && idx < rawTitle.length - 3) {
            rawTitle.substring(0, idx).trim()
        } else {
            rawTitle
        }
    }

    companion object {
        private const val MAX_ITEMS_PER_FEED = 10

        val defaultGlobalFeeds: List<FeedEndpoint> = listOf(
            // Official Chinese editions (arrive first in ~0.4–1.5s, already fluent Chinese)
            FeedEndpoint("https://qwenlm.github.io/zh/blog/index.xml", "通义千问 Qwen", "AI", 1.35),
            FeedEndpoint("https://news.un.org/feed/subscribe/zh/news/all/rss.xml", "联合国新闻", "World", 1.20),
            FeedEndpoint("https://feeds.bbci.co.uk/zhongwen/simp/rss.xml", "BBC 中文", "World", 1.25),
            FeedEndpoint("https://rss.dw.com/xml/rss-chi-all", "德国之声", "World", 1.15),
            FeedEndpoint("https://cn.nytimes.com/rss/", "纽约时报中文网", "World", 1.15),

            // Official AI Companies & Research Labs (6-12)
            FeedEndpoint("https://openai.com/news/rss.xml", "OpenAI", "AI", 1.35),
            FeedEndpoint("https://blog.google/technology/google-deepmind/rss/", "Google DeepMind", "AI", 1.35),
            FeedEndpoint(
                "https://news.google.com/rss/search?q=site:anthropic.com+when:30d&hl=en-US&gl=US&ceid=US:en",
                "Anthropic",
                "AI",
                1.30,
                stripTrailingDashSource = true
            ),
            FeedEndpoint("https://blogs.nvidia.com/feed/", "NVIDIA", "AI", 1.25),
            FeedEndpoint("https://about.fb.com/news/tag/ai/feed/", "Meta AI", "AI", 1.25),
            FeedEndpoint("https://engineering.fb.com/category/ml-applications/feed/", "Meta AI", "AI", 1.20),
            FeedEndpoint(
                "https://news.google.com/rss/search?q=DeepSeek+AI+when:30d&hl=en-US&gl=US&ceid=US:en",
                "DeepSeek",
                "AI",
                1.30,
                stripTrailingDashSource = true
            ),
            FeedEndpoint("https://github.com/deepseek-ai/DeepSeek-V3/releases.atom", "DeepSeek", "AI", 1.25),
            FeedEndpoint("https://qwenlm.github.io/blog/index.xml", "通义千问 Qwen", "AI", 1.20),

            // International AI News Media (1-5)
            FeedEndpoint("https://techcrunch.com/category/artificial-intelligence/feed/", "TechCrunch", "AI", 1.25),
            FeedEndpoint("https://www.theverge.com/rss/ai-artificial-intelligence/index.xml", "The Verge", "AI", 1.25),
            FeedEndpoint("https://www.wired.com/feed/tag/ai/latest/rss", "WIRED", "AI", 1.20),
            FeedEndpoint("https://www.technologyreview.com/feed/", "MIT Tech Review", "AI", 1.25),
            FeedEndpoint(
                "https://news.google.com/rss/search?q=site:venturebeat.com+AI+when:30d&hl=en-US&gl=US&ceid=US:en",
                "VentureBeat",
                "AI",
                1.20,
                stripTrailingDashSource = true
            ),

            // X (Twitter) AI Discussions & Hugging Face Blog
            FeedEndpoint(
                "https://news.google.com/rss/search?q=(site:x.com+OR+site:twitter.com)+(OpenAI+OR+Anthropic+OR+DeepSeek+OR+Qwen+OR+NVIDIA+OR+DeepMind+OR+Karpathy)+when:30d&hl=en-US&gl=US&ceid=US:en",
                "X (Twitter)",
                "AI",
                1.20,
                stripTrailingDashSource = true
            ),
            FeedEndpoint("https://huggingface.co/blog/feed.xml", "Hugging Face", "AI", 1.25),

            // Global World & Finance Coverage
            FeedEndpoint("https://feeds.bbci.co.uk/news/world/rss.xml", "BBC World", "World", 1.15),
            FeedEndpoint("https://search.cnbc.com/rs/search/combinedcms/view.xml?partnerId=wrss01&id=100727362", "CNBC World", "Finance", 1.15),
            FeedEndpoint("https://www.france24.com/en/rss", "France 24", "World", 1.10)
        )
    }
}
