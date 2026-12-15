package com.pulse.news.data.favorite

import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import kotlinx.coroutines.flow.Flow

/**
 * Deep module interface for persistent local favorites independent of hot-news cache rotation.
 */
interface FavoriteNewsStore {
    fun observeFavorites(domainFilter: NewsDomain? = null): Flow<List<NewsArticle>>
    fun observeFavoriteIds(): Flow<Set<String>>
    suspend fun findById(articleId: String): NewsArticle?
    suspend fun toggleFavorite(article: NewsArticle): Boolean
    suspend fun addFavorite(article: NewsArticle)
    suspend fun removeFavorite(articleId: String): NewsArticle?
}
