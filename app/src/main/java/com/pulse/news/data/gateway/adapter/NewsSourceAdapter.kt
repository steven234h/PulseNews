package com.pulse.news.data.gateway.adapter

import com.pulse.news.domain.model.NewsMedia

/**
 * Internal seam implemented by each public RSS/JSON/optional-key adapter.
 */
interface NewsSourceAdapter {
    val adapterName: String
    suspend fun fetchHot(): List<RawNewsItem>
    suspend fun searchLast30Days(keyword: String): List<RawNewsItem>
}

data class RawNewsItem(
    val title: String,
    val summary: String,
    val sourceName: String,
    val publishedAtMillis: Long,
    val articleUrl: String,
    val rawCategories: List<String> = emptyList(),
    val imageUrls: List<String> = emptyList(),
    val videoUrl: String? = null,
    val isDirectVideo: Boolean = false,
    val durationLabel: String? = null,
    val sourceWeight: Double = 1.0
) {
    fun toInitialMedia(): NewsMedia = NewsMedia.fromUrls(
        imageUrls = imageUrls,
        videoUrl = videoUrl,
        isDirectVideo = isDirectVideo,
        durationLabel = durationLabel
    )
}
