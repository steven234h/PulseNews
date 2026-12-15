package com.pulse.news.data.gateway

import com.pulse.news.domain.model.NewsArticle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class ProgressiveNewsSnapshot(
    val articles: List<NewsArticle>,
    val isStillSyncing: Boolean
)

data class HotFeedRefreshBatch(
    val articles: List<NewsArticle>,
    val freshRecommendedCount: Int,
    val isCycleReset: Boolean = false
)

/**
 * Deep module interface for multi-source, zero-backend news aggregation and 30-day web search.
 * Supports one-shot suspend calls, progressive cold-start streaming, and Recommendation-style warm rotation.
 */
interface NewsAggregationGateway {
    suspend fun fetchTodayHotNews(limit: Int = 20): Result<List<NewsArticle>>
    suspend fun searchWebNewsLast30Days(keyword: String): Result<List<NewsArticle>>

    suspend fun refreshRecommendedHotFeed(
        limit: Int = 20,
        seenArticleIds: Set<String> = emptySet(),
        currentDisplayedIds: Set<String> = emptySet(),
        forceNetworkReload: Boolean = false
    ): Result<HotFeedRefreshBatch> {
        return fetchTodayHotNews(limit).map { list ->
            val unseen = list.count { it.id !in seenArticleIds && it.id !in currentDisplayedIds }
            HotFeedRefreshBatch(articles = list, freshRecommendedCount = unseen, isCycleReset = false)
        }
    }

    fun streamTodayHotNews(limit: Int = 20): Flow<ProgressiveNewsSnapshot> = flow {
        val articles = fetchTodayHotNews(limit).getOrThrow()
        emit(ProgressiveNewsSnapshot(articles = articles, isStillSyncing = false))
    }

    fun streamSearchWebNewsLast30Days(keyword: String): Flow<ProgressiveNewsSnapshot> = flow {
        val articles = searchWebNewsLast30Days(keyword).getOrThrow()
        emit(ProgressiveNewsSnapshot(articles = articles, isStillSyncing = false))
    }
}
