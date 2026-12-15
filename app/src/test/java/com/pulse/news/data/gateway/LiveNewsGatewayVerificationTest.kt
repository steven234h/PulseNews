package com.pulse.news.data.gateway

import com.pulse.news.data.gateway.adapter.AiDeveloperCommunityAdapter
import com.pulse.news.data.gateway.adapter.BingNewsRssAdapter
import com.pulse.news.data.gateway.adapter.GdeltDocApiAdapter
import com.pulse.news.data.gateway.adapter.GlobalDirectRssAdapter
import com.pulse.news.data.gateway.adapter.GoogleNewsRssAdapter
import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.data.media.JsoupMediaMetadataExtractor
import com.pulse.news.data.network.NetworkClientFactory
import com.pulse.news.data.translation.YoudaoAndMyMemoryNewsTranslator
import com.pulse.news.domain.classifier.KeywordWeightedDomainClassifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Real-network verification against live international AI media, official AI labs,
 * developer communities, and automatic Chinese translation.
 */
class LiveNewsGatewayVerificationTest {

    private val cjkRegex = Regex("""[\u4E00-\u9FFF]""")

    @Test
    fun `live global AI gateway streams Chinese-translated hot news and bilingual 30-day search`() = runBlocking {
        val okHttp = NetworkClientFactory.createApiOkHttpClient()
        val extractor = JsoupMediaMetadataExtractor(okHttp)
        val translator = YoudaoAndMyMemoryNewsTranslator(okHttp)
        val gateway = MultiSourceNewsAggregationGateway(
            adapters = listOf(
                GlobalDirectRssAdapter(okHttp),
                AiDeveloperCommunityAdapter(okHttp),
                GoogleNewsRssAdapter(okHttp),
                BingNewsRssAdapter(okHttp),
                GdeltDocApiAdapter(okHttp)
            ),
            domainClassifier = KeywordWeightedDomainClassifier(),
            mediaMetadataExtractor = extractor,
            newsTranslator = translator
        )

        val firstSnapshot = gateway.streamTodayHotNews(limit = 20).first { it.articles.isNotEmpty() }
        val afterFirstHot = System.currentTimeMillis()
        assertTrue(
            "Expected 1..20 hot items in first progressive emission, got ${firstSnapshot.articles.size}",
            firstSnapshot.articles.size in 1..20
        )
        assertTrue(firstSnapshot.articles.all { it.publishedAtMillis in (afterFirstHot - NewsDateParser.THIRTY_DAYS_MILLIS)..afterFirstHot })
        assertTrue(firstSnapshot.articles.all { it.domainTag.label.isNotBlank() })
        assertTrue(
            "Expected hot headlines to be translated or native Chinese",
            firstSnapshot.articles.any { cjkRegex.containsMatchIn(it.title) }
        )

        // Bilingual search: Chinese keyword "大模型" should find & translate international AI articles
        val searchSnapshots = gateway.streamSearchWebNewsLast30Days("大模型").toList()
        val afterSearch = System.currentTimeMillis()
        assertFalse("Expected progressive search snapshots", searchSnapshots.isEmpty())
        val finalSearch = searchSnapshots.last()
        assertFalse("Expected non-empty live 30-day search results", finalSearch.articles.isEmpty())
        assertFalse("Final snapshot must mark isStillSyncing = false", finalSearch.isStillSyncing)
        assertTrue(finalSearch.articles.all { it.publishedAtMillis in (afterSearch - NewsDateParser.THIRTY_DAYS_MILLIS)..afterSearch })
        assertTrue(finalSearch.articles.all { it.domainTag.label.isNotBlank() })
        assertTrue(
            "Expected search results translated into Chinese",
            finalSearch.articles.count { cjkRegex.containsMatchIn(it.title) } >= (finalSearch.articles.size / 2).coerceAtLeast(1)
        )
    }
}
