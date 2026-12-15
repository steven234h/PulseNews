package com.pulse.news.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "hot_news")
data class HotNewsEntity(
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
    val rankOrder: Int,
    val cachedAtMillis: Long,
    val originalTitle: String? = null,
    val originalSummary: String? = null
)

@Dao
interface HotNewsDao {
    @Query("SELECT * FROM hot_news ORDER BY rankOrder ASC LIMIT 200")
    fun observeHotNews(): Flow<List<HotNewsEntity>>

    @Query("SELECT * FROM hot_news ORDER BY rankOrder ASC LIMIT 200")
    suspend fun getAllHotNews(): List<HotNewsEntity>

    @Query("SELECT * FROM hot_news WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): HotNewsEntity?

    @Query("DELETE FROM hot_news")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HotNewsEntity>)

    @Transaction
    suspend fun replaceAll(items: List<HotNewsEntity>) {
        clearAll()
        if (items.isNotEmpty()) {
            insertAll(items.take(20))
        }
    }

    @Transaction
    suspend fun appendArticles(newItems: List<HotNewsEntity>, maxTotal: Int = 200) {
        if (newItems.isEmpty()) return
        val existing = getAllHotNews()
        if (existing.size >= maxTotal) return
        val existingIds = existing.map { it.id }.toHashSet()
        val startRank = (existing.maxOfOrNull { it.rankOrder } ?: -1) + 1
        val remainingSlots = (maxTotal - existing.size).coerceAtLeast(0)
        val toInsert = newItems
            .filter { it.id !in existingIds }
            .take(remainingSlots)
            .mapIndexed { idx, entity -> entity.copy(rankOrder = startRank + idx) }
        if (toInsert.isNotEmpty()) {
            insertAll(toInsert)
        }
    }
}

internal object ArticleEntityMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun toHotEntity(article: NewsArticle, rankOrder: Int, cachedAtMillis: Long): HotNewsEntity {
        val video = article.media as? NewsMedia.Video
        return HotNewsEntity(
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
            rankOrder = rankOrder,
            cachedAtMillis = cachedAtMillis,
            originalTitle = article.originalTitle,
            originalSummary = article.originalSummary
        )
    }

    fun fromHotEntity(entity: HotNewsEntity, isFavorite: Boolean = false): NewsArticle {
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
            isFavorite = isFavorite,
            originalTitle = entity.originalTitle,
            originalSummary = entity.originalSummary
        )
    }
}
