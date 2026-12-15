package com.pulse.news.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "favorite_news")
data class FavoriteNewsEntity(
    @PrimaryKey val id: String,
    val title: String,
    val summary: String,
    val sourceName: String,
    val publishedAtMillis: Long,
    val articleUrl: String,
    val domainName: String,
    val imageUrlsJson: String,
    val videoUrl: String?,
    val isDirectVideo: Boolean,
    val videoDuration: String?,
    val favoritedAtMillis: Long,
    val originalTitle: String? = null,
    val originalSummary: String? = null
)

@Dao
interface FavoriteNewsDao {
    @Query("SELECT * FROM favorite_news ORDER BY favoritedAtMillis DESC")
    fun observeAll(): Flow<List<FavoriteNewsEntity>>

    @Query("SELECT * FROM favorite_news WHERE domainName = :domainName ORDER BY favoritedAtMillis DESC")
    fun observeByDomain(domainName: String): Flow<List<FavoriteNewsEntity>>

    @Query("SELECT id FROM favorite_news")
    fun observeFavoriteIds(): Flow<List<String>>

    @Query("SELECT * FROM favorite_news WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): FavoriteNewsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteNewsEntity)

    @Query("DELETE FROM favorite_news WHERE id = :id")
    suspend fun deleteById(id: String)
}

internal object FavoriteEntityMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun toEntity(article: NewsArticle, favoritedAtMillis: Long = System.currentTimeMillis()): FavoriteNewsEntity {
        val video = article.media as? NewsMedia.Video
        return FavoriteNewsEntity(
            id = article.id,
            title = article.title,
            summary = article.summary,
            sourceName = article.sourceName,
            publishedAtMillis = article.publishedAtMillis,
            articleUrl = article.articleUrl,
            domainName = article.domainTag.name,
            imageUrlsJson = json.encodeToString(article.media.allImageUrls()),
            videoUrl = video?.videoUrl,
            isDirectVideo = video?.isDirectStream ?: false,
            videoDuration = video?.durationLabel,
            favoritedAtMillis = favoritedAtMillis,
            originalTitle = article.originalTitle,
            originalSummary = article.originalSummary
        )
    }

    fun fromEntity(entity: FavoriteNewsEntity): NewsArticle {
        val images = runCatching { json.decodeFromString<List<String>>(entity.imageUrlsJson) }
            .getOrDefault(emptyList())
        return NewsArticle(
            id = entity.id,
            title = entity.title,
            summary = entity.summary,
            sourceName = entity.sourceName,
            publishedAtMillis = entity.publishedAtMillis,
            articleUrl = entity.articleUrl,
            domainTag = NewsDomain.fromLabelOrName(entity.domainName),
            media = NewsMedia.fromUrls(
                imageUrls = images,
                videoUrl = entity.videoUrl,
                isDirectVideo = entity.isDirectVideo,
                durationLabel = entity.videoDuration
            ),
            isFavorite = true,
            originalTitle = entity.originalTitle,
            originalSummary = entity.originalSummary
        )
    }
}
