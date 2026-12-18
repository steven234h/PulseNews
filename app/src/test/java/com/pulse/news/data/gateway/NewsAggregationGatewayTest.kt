package com.pulse.news.data.gateway

import com.pulse.news.data.gateway.adapter.BingNewsRssAdapter
import com.pulse.news.data.gateway.adapter.NewsSourceAdapter
import com.pulse.news.data.gateway.adapter.RawNewsItem
import com.pulse.news.data.gateway.adapter.RssFeedXmlParser
import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.data.media.MediaMetadataExtractor
import com.pulse.news.domain.classifier.KeywordWeightedDomainClassifier
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia
import com.pulse.news.ui.components.ImageUrlFallbackResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NewsAggregationGatewayTest {

    private val nowMillis = 1_796_900_000_000L
    private val noOpExtractor = object : MediaMetadataExtractor {
        override suspend fun enrichArticles(articles: List<NewsArticle>, maxConcurrency: Int) = articles
        override fun extractFromHtml(articleUrl: String, html: String, existingMedia: NewsMedia) = existingMedia
    }

    @Test
    fun `enforces strict 30 day window, deduplicates preserving richer media, and caps hot feed at 20`() = runTest {
        val thirtyOneDaysAgo = nowMillis - NewsDateParser.THIRTY_DAYS_MILLIS - 86_400_000L
        val twentyNineDaysAgo = nowMillis - NewsDateParser.THIRTY_DAYS_MILLIS + 86_400_000L

        val adapterA = object : NewsSourceAdapter {
            override val adapterName = "AdapterA"
            override suspend fun fetchHot(): List<RawNewsItem> = (1..25).map { idx ->
                val subjects = listOf(
                    "OpenAI launches reasoning chip architecture", "Federal Reserve signals rate pause",
                    "European Union green energy summit accord", "SpaceX Starship orbital booster catch",
                    "Oscars box office milestone record broken", "Premier League derby thrilling comeback",
                    "Tesla solid-state battery pilot line", "WHO releases winter vaccine guidance",
                    "NATO air defense exercise in Baltic Sea", "Apple expands silicon hardware roadmap",
                    "Crude oil and gold futures surge", "Winter storm disrupts Atlantic flights",
                    "TSMC next-gen lithography breakthrough", "Boston Marathon draws record runners",
                    "Boeing unveils updated long-range jet", "AI accelerates protein folding drugs",
                    "Digital euro cross-border settlement test", "Google quantum error correction milestone",
                    "Global climate talks focus on carbon", "Waymo expands robotaxi service zone",
                    "London Underground upgrades smart gates", "Louvre opens digital art exhibition",
                    "MIT unveils next-gen grid storage", "FIFA introduces automated offside tech",
                    "Global trade exports rebound sharply"
                )
                RawNewsItem(
                    title = subjects[idx - 1],
                    summary = "Global report summary #$idx",
                    sourceName = "BBC World",
                    publishedAtMillis = nowMillis - idx * 60_000L,
                    articleUrl = "https://example.com/hot/$idx",
                    imageUrls = emptyList()
                )
            }

            override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> = listOf(
                RawNewsItem(
                    title = "Expired 31-day-old AI article must be dropped",
                    summary = "31 days ago",
                    sourceName = "Archive",
                    publishedAtMillis = thirtyOneDaysAgo,
                    articleUrl = "https://example.com/old"
                ),
                RawNewsItem(
                    title = "OpenAI releases new multimodal model",
                    summary = "Short summary",
                    sourceName = "SourceA",
                    publishedAtMillis = twentyNineDaysAgo,
                    articleUrl = "https://example.com/ai-1?utm_source=rss"
                )
            )
        }

        val adapterB = object : NewsSourceAdapter {
            override val adapterName = "AdapterB"
            override suspend fun fetchHot(): List<RawNewsItem> = throw IOException("Simulated timeout")
            override suspend fun searchLast30Days(keyword: String): List<RawNewsItem> = listOf(
                RawNewsItem(
                    title = "OpenAI releases new multimodal model",
                    summary = "Detailed multimedia coverage summary",
                    sourceName = "SourceB",
                    publishedAtMillis = twentyNineDaysAgo + 1000L,
                    articleUrl = "https://example.com/ai-1",
                    imageUrls = listOf("https://cdn.example.com/ai.jpg")
                )
            )
        }

        val gateway = MultiSourceNewsAggregationGateway(
            adapters = listOf(adapterA, adapterB),
            domainClassifier = KeywordWeightedDomainClassifier(),
            mediaMetadataExtractor = noOpExtractor,
            clockMillisProvider = { nowMillis }
        )

        val hotResult = gateway.fetchTodayHotNews(limit = 20)
        assertTrue(hotResult.isSuccess)
        assertEquals(20, hotResult.getOrThrow().size)

        val searchResult = gateway.searchWebNewsLast30Days("OpenAI")
        assertTrue(searchResult.isSuccess)
        val searchItems = searchResult.getOrThrow()
        assertEquals(1, searchItems.size)
        assertTrue(searchItems.first().media is NewsMedia.SingleImage)
        assertTrue(searchItems.first().publishedAtMillis >= nowMillis - NewsDateParser.THIRTY_DAYS_MILLIS)
    }

    @Test
    fun `bing rss adapter decodes apiclick redirect url without double decoding percent values`() = runBlocking {
        val server = MockWebServer()
        val rssPayload = """
            <?xml version="1.0" encoding="utf-8" ?>
            <rss version="2.0" xmlns:News="https://www.bing.com/news/search?q=AI&amp;format=RSS">
              <channel>
                <item>
                  <title>AI Chip Breakthrough</title>
                  <link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;url=https%3a%2f%2fnews.example.com%2fai%2520chip.html</link>
                  <description>Next-gen compute cluster unveiled.</description>
                  <pubDate>Thu, 10 Dec 2026 02:00:00 GMT</pubDate>
                  <News:Source>Reuters</News:Source>
                  <News:Image>http://www.bing.com/th?id=ONUT.12345&amp;pid=News</News:Image>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        server.enqueue(MockResponse().setBody(rssPayload).setResponseCode(200))

        try {
            val adapter = BingNewsRssAdapter(
                okHttpClient = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build(),
                endpointBaseUrl = "http://127.0.0.1:${server.port}/news/search"
            )
            val items = adapter.searchLast30Days("AI")
            assertEquals(1, items.size)
            assertEquals("https://news.example.com/ai%20chip.html", items.first().articleUrl)
            assertEquals("Reuters", items.first().sourceName)
            assertTrue(items.first().imageUrls.first().startsWith("https://www.bing.com/th?id=ONUT.12345"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `rss parser parses Atom entries with nested author and upgrades BBC thumbnail resolution`() {
        val atomXml = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <author><name>Jay Peters</name></author>
                <title type="html"><![CDATA[Tech Giant Reveals Next-Gen Chip]]></title>
                <link rel="alternate" type="text/html" href="https://www.theverge.com/tech/123" />
                <published>2026-12-09T19:45:02-05:00</published>
                <category term="Technology" />
                <summary type="html"><![CDATA[<img src="https://ichef.bbci.co.uk/ace/standard/240/cpsprodpb/demo.jpg" /> Chip announcement details.]]></summary>
              </entry>
            </feed>
        """.trimIndent()

        val entries = RssFeedXmlParser.parseRssItems(atomXml)
        assertEquals(1, entries.size)
        val entry = entries.first()
        assertEquals("https://www.theverge.com/tech/123", entry.link)
        assertEquals("Jay Peters", entry.source)
        val imgs = RssFeedXmlParser.extractImagesFromHtmlFragment(entry.descriptionHtml)
        assertEquals(listOf("https://ichef.bbci.co.uk/ace/standard/800/cpsprodpb/demo.jpg"), imgs)
    }

    @Test
    fun `streamTodayHotNews emits fast adapter items immediately before slow adapter finishes`() = runTest {
        val fastAdapter = object : NewsSourceAdapter {
            override val adapterName = "FastBBC"
            override suspend fun fetchHot(): List<RawNewsItem> = listOf(
                RawNewsItem(
                    title = "Fast Global Headline Arrives First",
                    summary = "Breaking international news",
                    sourceName = "BBC World",
                    publishedAtMillis = nowMillis - 60_000L,
                    articleUrl = "https://www.bbc.co.uk/news/1",
                    imageUrls = listOf("https://ichef.bbci.co.uk/ace/standard/800/demo.jpg")
                )
            )

            override suspend fun searchLast30Days(keyword: String) = emptyList<RawNewsItem>()
        }

        val slowAdapter = object : NewsSourceAdapter {
            override val adapterName = "SlowFeed"
            override suspend fun fetchHot(): List<RawNewsItem> {
                delay(400)
                return listOf(
                    RawNewsItem(
                        title = "Second Global Tech Update",
                        summary = "Tech update",
                        sourceName = "TechCrunch",
                        publishedAtMillis = nowMillis - 120_000L,
                        articleUrl = "https://techcrunch.com/2",
                        imageUrls = listOf("https://techcrunch.com/cover.jpg")
                    )
                )
            }

            override suspend fun searchLast30Days(keyword: String) = emptyList<RawNewsItem>()
        }

        val gateway = MultiSourceNewsAggregationGateway(
            adapters = listOf(fastAdapter, slowAdapter),
            domainClassifier = KeywordWeightedDomainClassifier(),
            mediaMetadataExtractor = noOpExtractor,
            clockMillisProvider = { nowMillis }
        )

        val snapshots = gateway.streamTodayHotNews(limit = 20).toList()
        assertTrue("Expected >= 2 progressive snapshots, got ${snapshots.size}", snapshots.size >= 2)
        assertEquals(1, snapshots.first().articles.size)
        assertTrue(snapshots.first().isStillSyncing)
        assertEquals(2, snapshots.last().articles.size)
        assertFalse(snapshots.last().isStillSyncing)
    }

    @Test
    fun `consecutive Pulse refreshes serve unseen batches from candidate pool without repeating previous batch and rotate cleanly on exhaustion`() = runTest {
        val subjects = listOf(
            "OpenAI launches reasoning chip architecture",
            "Federal Reserve signals rate pause ahead",
            "European Union green energy summit accord",
            "SpaceX Starship orbital booster catch",
            "Oscars box office milestone record broken",
            "Premier League derby thrilling comeback",
            "Tesla solid-state battery pilot line",
            "WHO releases winter vaccine guidance",
            "NATO air defense exercise in Baltic Sea",
            "Apple expands silicon hardware roadmap",
            "Crude oil and gold futures surge",
            "Winter storm disrupts Atlantic flights",
            "TSMC next-gen lithography breakthrough",
            "Boston Marathon draws record runners",
            "Boeing unveils updated long-range jet",
            "Protein folding drugs accelerate trials",
            "Digital euro cross-border settlement test",
            "Google quantum error correction milestone",
            "Global climate talks focus on carbon",
            "Waymo expands robotaxi service zone",
            "London Underground upgrades smart gates",
            "Louvre opens digital art exhibition",
            "MIT unveils next-gen grid storage",
            "FIFA introduces automated offside tech",
            "Global trade exports rebound sharply",
            "Anthropic expands safety evaluation suite",
            "DeepSeek releases sparse attention paper",
            "NVIDIA announces robotics simulation platform",
            "Meta AI open sources multilingual codec",
            "Qwen introduces long-context reasoning model",
            "Hugging Face launches synthetic dataset hub",
            "Linux kernel adds rust scheduler patches",
            "CERN collides heavy ions at record energy",
            "Tokyo subway tests contactless palm payment",
            "NASA Mars rover drills ancient lakebed",
            "Munich security conference debates cyber treaty",
            "IMF revises emerging markets growth outlook",
            "Bank of Japan reviews yield curve target",
            "IMF tracks sovereign bond issuance surge",
            "Airbus tests hydrogen fuel cell demonstrator",
            "Oxford team develops malaria booster candidate",
            "UNESCO adds coastal wetlands heritage sites",
            "Melbourne hosts Formula One season opener",
            "Wimbledon trials electronic line calling cameras",
            "Kyoto craftsmen digitize centuries-old textiles"
        )
        assertEquals(45, subjects.size)

        var fetchCallCount = 0
        val adapter = object : NewsSourceAdapter {
            override val adapterName = "RecommendationPoolAdapter"
            override suspend fun fetchHot(): List<RawNewsItem> {
                fetchCallCount += 1
                return subjects.mapIndexed { idx, title ->
                    RawNewsItem(
                        title = title,
                        summary = "Detailed international coverage on $title",
                        sourceName = "Source-${idx % 7}",
                        publishedAtMillis = nowMillis - idx * 60_000L,
                        articleUrl = "https://news.example.com/article/$idx",
                        imageUrls = listOf("https://cdn.example.com/img/$idx.jpg")
                    )
                }
            }

            override suspend fun searchLast30Days(keyword: String) = emptyList<RawNewsItem>()
        }

        val gateway = MultiSourceNewsAggregationGateway(
            adapters = listOf(adapter),
            domainClassifier = KeywordWeightedDomainClassifier(),
            mediaMetadataExtractor = noOpExtractor,
            clockMillisProvider = { nowMillis }
        )

        // Refresh #1: cold pool fetch -> 20 unseen articles
        val batch1 = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = emptySet(),
            currentDisplayedIds = emptySet()
        ).getOrThrow()
        assertEquals(20, batch1.articles.size)
        assertEquals(20, batch1.freshRecommendedCount)
        assertFalse(batch1.isCycleReset)
        assertEquals(1, fetchCallCount)
        val batch1Ids = batch1.articles.map { it.id }.toSet()

        // Refresh #2 immediately after: warm candidate pool serves 20 brand-new unseen articles without network reload
        val batch2 = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = batch1Ids,
            currentDisplayedIds = batch1Ids
        ).getOrThrow()
        assertEquals(20, batch2.articles.size)
        assertEquals(20, batch2.freshRecommendedCount)
        assertFalse(batch2.isCycleReset)
        assertEquals(1, fetchCallCount)
        val batch2Ids = batch2.articles.map { it.id }.toSet()
        assertTrue("Batch 2 must contain zero duplicates from Batch 1", batch1Ids.intersect(batch2Ids).isEmpty())

        // Refresh #3: only 5 unseen remain (< 20) -> triggers live reload, puts all 5 unseen first + fills to 20
        val seenSoFar = batch1Ids + batch2Ids
        val batch3 = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = seenSoFar,
            currentDisplayedIds = batch2Ids
        ).getOrThrow()
        assertEquals(20, batch3.articles.size)
        assertEquals(5, batch3.freshRecommendedCount)
        assertFalse(batch3.isCycleReset)
        assertEquals(2, fetchCallCount)
        val batch3Ids = batch3.articles.map { it.id }.toSet()
        val remaining5Ids = batch3.articles.take(5).map { it.id }.toSet()
        assertTrue("Top 5 items must be the remaining unseen articles", remaining5Ids.intersect(seenSoFar).isEmpty())

        // Refresh #4: all 45 seen -> cycle reset rotates out currently displayed batch3Ids
        val all45Ids = seenSoFar + remaining5Ids
        val batch4 = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = all45Ids,
            currentDisplayedIds = batch3Ids
        ).getOrThrow()
        assertEquals(20, batch4.articles.size)
        assertEquals(0, batch4.freshRecommendedCount)
        assertTrue(batch4.isCycleReset)
        val batch4Ids = batch4.articles.map { it.id }.toSet()
        assertTrue("Cycle reset must not repeat currently on-screen batch3 articles", batch3Ids.intersect(batch4Ids).isEmpty())
    }

    @Test
    fun `bottom loadMore serves 15 unseen items from warm candidate pool with zero overlap`() = runTest {
        val subjects = listOf(
            "OpenAI announces multimodal tool API",
            "Federal Reserve updates inflation projections",
            "European clean hydrogen corridor approved",
            "SpaceX completes rapid booster turnaround",
            "Academy announces global film shortlist",
            "Champions League quarterfinal draw released",
            "BYD unveils fast-charging solid cell",
            "WHO publishes seasonal influenza outlook",
            "Baltic naval interoperability drills conclude",
            "Apple introduces custom modem architecture",
            "Copper futures climb on grid demand",
            "North Atlantic storm diverts flights",
            "TSMC expands Arizona fab cleanroom",
            "Tokyo Marathon opens international lottery",
            "Airbus delivers composite fuselage jet",
            "AlphaFold accelerates antibiotic screening",
            "Digital euro offline wallet piloted",
            "Google scales superconducting qubit array",
            "Global methane reduction pledge signed",
            "Waymo extends autonomous airport pickups",
            "Eurostar trials biometric border gates",
            "Louvre restores Renaissance gallery wing",
            "MIT demonstrates iron-air grid battery",
            "FIFA deploys semi-automated VAR optics",
            "ASEAN manufacturing PMI rises sharply",
            "Anthropic releases constitutional classifier paper",
            "DeepSeek optimizes MoE routing kernels",
            "NVIDIA ships Jetson robotics developer kit",
            "Meta open-sources spatial audio codec",
            "Qwen releases quantized edge vision model",
            "Hugging Face launches benchmark leaderboard",
            "Rust async traits stabilize in compiler",
            "CERN tests high-luminosity magnet coil",
            "Osaka metro rolls out tap-to-ride rail",
            "NASA rover maps Martian delta strata",
            "Nordic nations sign grid resilience pact",
            "IMF tracks global semiconductor trade",
            "Bank of Japan adjusts bond purchases",
            "London Museum opens digital archive vault",
            "Oxford team publishes dengue trial data"
        )
        assertEquals(40, subjects.size)

        var fetchCallCount = 0
        val adapter = object : NewsSourceAdapter {
            override val adapterName = "LoadMorePoolAdapter"
            override suspend fun fetchHot(): List<RawNewsItem> {
                fetchCallCount += 1
                return subjects.mapIndexed { idx, title ->
                    RawNewsItem(
                        title = title,
                        summary = "Summary about $title",
                        sourceName = "Publisher-${idx % 6}",
                        publishedAtMillis = nowMillis - idx * 90_000L,
                        articleUrl = "https://feed.example.org/news/$idx",
                        imageUrls = listOf("https://cdn.example.org/p/$idx.jpg")
                    )
                }
            }

            override suspend fun searchLast30Days(keyword: String) = emptyList<RawNewsItem>()
        }

        val gateway = MultiSourceNewsAggregationGateway(
            adapters = listOf(adapter),
            domainClassifier = KeywordWeightedDomainClassifier(),
            mediaMetadataExtractor = noOpExtractor,
            clockMillisProvider = { nowMillis }
        )

        val initial = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = emptySet(),
            currentDisplayedIds = emptySet()
        ).getOrThrow()
        assertEquals(20, initial.articles.size)
        assertEquals(1, fetchCallCount)

        val initialIds = initial.articles.map { it.id }.toSet()
        val page2 = gateway.refreshRecommendedHotFeed(
            limit = 15,
            seenArticleIds = initialIds,
            currentDisplayedIds = initialIds,
            forceNetworkReload = false
        ).getOrThrow()

        assertEquals(15, page2.articles.size)
        assertEquals(15, page2.freshRecommendedCount)
        assertFalse(page2.isCycleReset)
        assertEquals(1, fetchCallCount)
        val page2Ids = page2.articles.map { it.id }.toSet()
        assertTrue("Bottom load-more page must have zero overlap with initial 20", initialIds.intersect(page2Ids).isEmpty())
    }

    @Test
    fun `rss parser filters non-image media tags, resizes wp-content uploads, and image resolver builds wsrv fallbacks`() {
        val rssXml = """
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <item>
                  <title>TechCrunch AI Update</title>
                  <link>https://techcrunch.com/2026/12/18/ai-update/</link>
                  <pubDate>Fri, 18 Dec 2026 01:00:00 GMT</pubDate>
                  <media:content url="https://techcrunch.com/wp-content/uploads/2026/12/hero.jpg" medium="image" />
                  <media:content url="https://cdn.example.com/clip.mp4" medium="video" type="video/mp4" />
                  <description>Summary text.</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = RssFeedXmlParser.parseRssItems(rssXml)
        assertEquals(1, items.size)
        val entry = items.first()
        assertEquals(listOf("https://techcrunch.com/wp-content/uploads/2026/12/hero.jpg?w=720"), entry.mediaUrls)
        assertEquals("https://cdn.example.com/clip.mp4", entry.enclosureUrl)

        val directFirst = ImageUrlFallbackResolver.buildCandidates("https://example.com/cover.jpg")
        assertEquals(2, directFirst.size)
        assertEquals("https://example.com/cover.jpg", directFirst[0])
        assertTrue(directFirst[1].startsWith("https://wsrv.nl/?url="))

        val proxyFirst = ImageUrlFallbackResolver.buildCandidates("https://static01.nyt.com/images/hero.jpg")
        assertEquals(2, proxyFirst.size)
        assertTrue(proxyFirst[0].startsWith("https://wsrv.nl/?url="))
        assertEquals("https://static01.nyt.com/images/hero.jpg", proxyFirst[1])
    }
}
