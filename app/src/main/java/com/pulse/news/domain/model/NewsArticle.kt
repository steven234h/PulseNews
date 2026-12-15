package com.pulse.news.domain.model

import kotlinx.serialization.Serializable

/**
 * Canonical news item across Home Hot Feed, 30-day Full-Web Search, Detail, and Favorites.
 */
@Serializable
data class NewsArticle(
    val id: String,
    val title: String,
    val summary: String,
    val sourceName: String,
    val publishedAtMillis: Long,
    val articleUrl: String,
    val domainTag: NewsDomain,
    val media: NewsMedia,
    val isFavorite: Boolean = false,
    val originalTitle: String? = null,
    val originalSummary: String? = null
) {
    val isTranslated: Boolean
        get() = !originalTitle.isNullOrBlank() && originalTitle != title
}
