package com.pulse.news.data.media

import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia

/**
 * Deep module interface for sniffing OpenGraph/Twitter/HTML5 image & video metadata
 * when RSS/JSON entries lack complete rich media.
 */
interface MediaMetadataExtractor {
    suspend fun enrichArticles(
        articles: List<NewsArticle>,
        maxConcurrency: Int = 6
    ): List<NewsArticle>

    fun extractFromHtml(
        articleUrl: String,
        html: String,
        existingMedia: NewsMedia = NewsMedia.TextOnly
    ): NewsMedia
}
