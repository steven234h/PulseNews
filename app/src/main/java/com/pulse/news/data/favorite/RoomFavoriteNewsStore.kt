package com.pulse.news.data.favorite

import com.pulse.news.data.local.FavoriteEntityMapper
import com.pulse.news.data.local.FavoriteNewsDao
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomFavoriteNewsStore(
    private val favoriteNewsDao: FavoriteNewsDao,
    private val clockMillisProvider: () -> Long = { System.currentTimeMillis() }
) : FavoriteNewsStore {

    override fun observeFavorites(domainFilter: NewsDomain?): Flow<List<NewsArticle>> {
        val sourceFlow = if (domainFilter == null) {
            favoriteNewsDao.observeAll()
        } else {
            favoriteNewsDao.observeByDomain(domainFilter.name)
        }
        return sourceFlow.map { entities ->
            entities.map(FavoriteEntityMapper::fromEntity)
        }
    }

    override fun observeFavoriteIds(): Flow<Set<String>> {
        return favoriteNewsDao.observeFavoriteIds().map { it.toSet() }
    }

    override suspend fun findById(articleId: String): NewsArticle? {
        return favoriteNewsDao.findById(articleId)?.let(FavoriteEntityMapper::fromEntity)
    }

    override suspend fun toggleFavorite(article: NewsArticle): Boolean {
        val existing = favoriteNewsDao.findById(article.id)
        return if (existing != null) {
            favoriteNewsDao.deleteById(article.id)
            false
        } else {
            favoriteNewsDao.upsert(FavoriteEntityMapper.toEntity(article, clockMillisProvider()))
            true
        }
    }

    override suspend fun addFavorite(article: NewsArticle) {
        favoriteNewsDao.upsert(FavoriteEntityMapper.toEntity(article, clockMillisProvider()))
    }

    override suspend fun removeFavorite(articleId: String): NewsArticle? {
        val existing = favoriteNewsDao.findById(articleId) ?: return null
        favoriteNewsDao.deleteById(articleId)
        return FavoriteEntityMapper.fromEntity(existing)
    }
}
