package com.pulse.news.domain.model

import kotlinx.serialization.Serializable

/**
 * Polymorphic rich media representation driving Pulse feed card layout and playback mode.
 */
@Serializable
sealed interface NewsMedia {

    @Serializable
    data object TextOnly : NewsMedia

    @Serializable
    data class SingleImage(
        val imageUrl: String
    ) : NewsMedia

    @Serializable
    data class ThreeImages(
        val imageUrls: List<String>
    ) : NewsMedia {
        init {
            require(imageUrls.size == 3) { "ThreeImages requires exactly 3 URLs, got ${imageUrls.size}" }
        }
    }

    @Serializable
    data class Video(
        val videoUrl: String,
        val coverImageUrl: String? = null,
        val isDirectStream: Boolean = isDirectVideoUrl(videoUrl),
        val durationLabel: String? = null
    ) : NewsMedia

    fun primaryCoverUrl(): String? = when (this) {
        TextOnly -> null
        is SingleImage -> imageUrl
        is ThreeImages -> imageUrls.firstOrNull()
        is Video -> coverImageUrl
    }

    fun allImageUrls(): List<String> = when (this) {
        TextOnly -> emptyList()
        is SingleImage -> listOf(imageUrl)
        is ThreeImages -> imageUrls
        is Video -> listOfNotNull(coverImageUrl)
    }

    companion object {
        private val directVideoRegex = Regex(
            """^.+\.(?:mp4|m3u8|webm|mov|mkv|mpd)(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE
        )

        fun isDirectVideoUrl(url: String): Boolean = directVideoRegex.matches(url.trim())

        fun fromUrls(
            imageUrls: List<String>,
            videoUrl: String? = null,
            isDirectVideo: Boolean = videoUrl?.let(::isDirectVideoUrl) ?: false,
            durationLabel: String? = null
        ): NewsMedia {
            val cleanedImages = imageUrls
                .map { it.trim() }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
                .distinct()

            val cleanedVideo = videoUrl?.trim()?.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }

            if (cleanedVideo != null) {
                return Video(
                    videoUrl = cleanedVideo,
                    coverImageUrl = cleanedImages.firstOrNull(),
                    isDirectStream = isDirectVideo || isDirectVideoUrl(cleanedVideo),
                    durationLabel = durationLabel
                )
            }

            return when {
                cleanedImages.size >= 3 -> ThreeImages(cleanedImages.take(3))
                cleanedImages.isNotEmpty() -> SingleImage(cleanedImages.first())
                else -> TextOnly
            }
        }
    }
}
