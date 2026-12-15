package com.pulse.news.data.favorite

import com.pulse.news.data.local.FavoriteNewsDao
import com.pulse.news.data.local.FavoriteNewsEntity
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteNewsStoreTest {

    private class FakeFavoriteNewsDao : FavoriteNewsDao {
        private val rows = MutableStateFlow<LinkedHashMap<String, FavoriteNewsEntity>>(LinkedHashMap())

        override fun observeAll(): Flow<List<FavoriteNewsEntity>> =
            rows.map { it.values.sortedByDescending { e -> e.favoritedAtMillis } }

        override fun observeByDomain(domainName: String): Flow<List<FavoriteNewsEntity>> =
            rows.map { it.values.filter { e -> e.domainName == domainName }.sortedByDescending { e -> e.favoritedAtMillis } }

        override fun observeFavoriteIds(): Flow<List<String>> =
            rows.map { it.keys.toList() }

        override suspend fun findById(id: String): FavoriteNewsEntity? = rows.value[id]

        override suspend fun upsert(entity: FavoriteNewsEntity) {
            val copy = LinkedHashMap(rows.value)
            copy[entity.id] = entity
            rows.value = copy
        }

        override suspend fun deleteById(id: String) {
            val copy = LinkedHashMap(rows.value)
            copy.remove(id)
            rows.value = copy
        }
    }

    @Test
    fun `persists full snapshot including domain and rich media and supports domain filtering and undo`() = runTest {
        var now = 1_000_000L
        val store: FavoriteNewsStore = RoomFavoriteNewsStore(FakeFavoriteNewsDao()) {
            now += 100L
            now
        }

        val videoArticle = NewsArticle(
            id = "vid-1",
            title = "AI 算力大会直击",
            summary = "现场视频报道",
            sourceName = "中新网视频",
            publishedAtMillis = 1_796_800_000_000L,
            articleUrl = "https://example.com/v1",
            domainTag = NewsDomain.TECH_AI,
            media = NewsMedia.Video(
                videoUrl = "https://cdn.example.com/ai.mp4",
                coverImageUrl = "https://cdn.example.com/ai.jpg",
                isDirectStream = true,
                durationLabel = "02:15"
            )
        )
        val threeImageArticle = NewsArticle(
            id = "img-3",
            title = "新能源车企季度销量创新高",
            summary = "多图解析",
            sourceName = "汽车周刊",
            publishedAtMillis = 1_796_810_000_000L,
            articleUrl = "https://example.com/auto",
            domainTag = NewsDomain.AUTO,
            media = NewsMedia.ThreeImages(
                listOf("https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg", "https://cdn.example.com/3.jpg")
            )
        )

        assertTrue(store.toggleFavorite(videoArticle))
        assertTrue(store.toggleFavorite(threeImageArticle))

        val allFavs = store.observeFavorites(null).first()
        assertEquals(2, allFavs.size)

        val techFavs = store.observeFavorites(NewsDomain.TECH_AI).first()
        assertEquals(1, techFavs.size)
        val savedVideo = techFavs.first()
        assertTrue(savedVideo.media is NewsMedia.Video)
        assertEquals("https://cdn.example.com/ai.mp4", (savedVideo.media as NewsMedia.Video).videoUrl)
        assertTrue(savedVideo.isFavorite)

        // Remove and undo restore
        val removed = store.removeFavorite("img-3")
        assertNotNull(removed)
        assertEquals(setOf("vid-1"), store.observeFavoriteIds().first())

        store.addFavorite(removed!!)
        assertEquals(setOf("vid-1", "img-3"), store.observeFavoriteIds().first())

        // Toggle off
        assertFalse(store.toggleFavorite(videoArticle))
        assertEquals(setOf("img-3"), store.observeFavoriteIds().first())
    }
}
