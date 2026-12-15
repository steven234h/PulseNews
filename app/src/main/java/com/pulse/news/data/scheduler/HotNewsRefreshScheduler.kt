package com.pulse.news.data.scheduler

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pulse.news.PulseNewsApplication
import com.pulse.news.data.gateway.NewsAggregationGateway
import com.pulse.news.data.local.ArticleEntityMapper
import com.pulse.news.data.local.HotNewsDao
import com.pulse.news.data.local.HotNewsEntity
import com.pulse.news.data.local.RefreshPreferencesStore
import com.pulse.news.domain.model.NewsArticle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

enum class RefreshReason {
    BACKGROUND_SCHEDULED,
    FOREGROUND_COMPENSATION,
    MANUAL
}

data class RefreshOutcome(
    val articleCount: Int,
    val freshRecommendedCount: Int,
    val isCycleReset: Boolean,
    val hasListChanged: Boolean,
    val refreshedAtMillis: Long,
    val formattedSlot: String,
    val reason: RefreshReason
)

data class LoadMoreOutcome(
    val addedCount: Int,
    val hasMore: Boolean
)

/**
 * Deep module orchestrating daily 09:00 / 12:00 / 19:00 WorkManager scheduling,
 * ON_RESUME foreground cross-slot compensation, cold-start streaming, and
 * Recommendation-style atomic warm rotation without mid-refresh list reshuffling.
 */
class HotNewsRefreshScheduler(
    private val context: Context,
    private val gateway: NewsAggregationGateway,
    private val hotNewsDao: HotNewsDao,
    private val preferencesStore: RefreshPreferencesStore,
    private val slotCalculator: RefreshSlotCalculator = RefreshSlotCalculator()
) {

    private val refreshMutex = Mutex()

    fun scheduleNextSlot() {
        val delayMs = slotCalculator.delayMillisToNextSlot()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<HotNewsRefreshWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun refreshIfDueOnResume(
        onFirstArticlesAvailable: () -> Unit = {}
    ): Result<RefreshOutcome>? {
        val lastMillis = preferencesStore.getLastRefreshTimestampMillis()
        val cachedCount = hotNewsDao.getAllHotNews().size
        val needsRefresh = cachedCount == 0 || slotCalculator.shouldCompensateOnResume(lastMillis)
        if (!needsRefresh) {
            return null
        }
        return refreshProgressively(
            reason = RefreshReason.FOREGROUND_COMPENSATION,
            onFirstArticlesAvailable = onFirstArticlesAvailable
        )
    }

    suspend fun refreshNow(reason: RefreshReason): Result<RefreshOutcome> = refreshMutex.withLock {
        runCatching {
            val existingEntities = hotNewsDao.getAllHotNews()
            executeWarmAtomicRefresh(existingEntities, reason)
        }
    }

    /**
     * Cold start (empty Room cache): streams batches into Room progressively so the screen
     * becomes interactive in ~0.6s.
     * Warm refresh (articles already displayed): keeps existing items completely steady while
     * assembling the next unseen Pulse recommendation batch, then performs one atomic swap.
     */
    suspend fun refreshProgressively(
        reason: RefreshReason,
        onFirstArticlesAvailable: () -> Unit = {}
    ): Result<RefreshOutcome> = refreshMutex.withLock {
        runCatching {
            val existingEntities = hotNewsDao.getAllHotNews()
            if (existingEntities.isNotEmpty()) {
                val outcome = executeWarmAtomicRefresh(existingEntities, reason)
                onFirstArticlesAvailable()
                return@runCatching outcome
            }

            var latestArticles: List<NewsArticle> = emptyList()
            var signaledFirst = false

            gateway.streamTodayHotNews(limit = 20).collect { snapshot ->
                if (snapshot.articles.isNotEmpty()) {
                    latestArticles = snapshot.articles.take(20)
                    val nowMillis = slotCalculator.nowZoned().toInstant().toEpochMilli()
                    val entities = latestArticles.mapIndexed { index, article ->
                        ArticleEntityMapper.toHotEntity(
                            article = article,
                            rankOrder = index,
                            cachedAtMillis = nowMillis
                        )
                    }
                    hotNewsDao.replaceAll(entities)
                    if (!signaledFirst) {
                        signaledFirst = true
                        onFirstArticlesAvailable()
                    }
                }
            }

            if (latestArticles.isEmpty()) {
                error("无法获取全球热点新闻，请检查网络连接后重试")
            }

            val nowMillis = slotCalculator.nowZoned().toInstant().toEpochMilli()
            preferencesStore.appendShownHotArticleIds(latestArticles.map { it.id })
            preferencesStore.recordHotRefresh(nowMillis, latestArticles.size)
            scheduleNextSlot()
            RefreshOutcome(
                articleCount = latestArticles.size,
                freshRecommendedCount = latestArticles.size,
                isCycleReset = false,
                hasListChanged = true,
                refreshedAtMillis = nowMillis,
                formattedSlot = slotCalculator.formatSlotTime(nowMillis),
                reason = reason
            )
        }
    }

    suspend fun loadMoreHotNews(pageSize: Int = 15): Result<LoadMoreOutcome> = refreshMutex.withLock {
        runCatching {
            val existing = hotNewsDao.getAllHotNews()
            if (existing.size >= 180) {
                return@runCatching LoadMoreOutcome(addedCount = 0, hasMore = false)
            }
            val currentIds = existing.map { it.id }.toSet()
            val seenIds = (preferencesStore.getShownHotArticleIds() + currentIds).toSet()
            val batch = gateway.refreshRecommendedHotFeed(
                limit = pageSize.coerceIn(1, 20),
                seenArticleIds = seenIds,
                currentDisplayedIds = currentIds,
                forceNetworkReload = false
            ).getOrThrow()

            val trulyNew = batch.articles.filter { it.id !in currentIds }
            if (trulyNew.isEmpty()) {
                return@runCatching LoadMoreOutcome(addedCount = 0, hasMore = false)
            }

            val nowMillis = slotCalculator.nowZoned().toInstant().toEpochMilli()
            val entities = trulyNew.mapIndexed { index, article ->
                ArticleEntityMapper.toHotEntity(
                    article = article,
                    rankOrder = index,
                    cachedAtMillis = nowMillis
                )
            }
            hotNewsDao.appendArticles(entities)
            if (batch.isCycleReset) {
                preferencesStore.resetShownHotArticleIds((currentIds + trulyNew.map { it.id }).toList())
            } else {
                preferencesStore.appendShownHotArticleIds(trulyNew.map { it.id })
            }
            LoadMoreOutcome(addedCount = trulyNew.size, hasMore = true)
        }
    }

    private suspend fun executeWarmAtomicRefresh(
        existingEntities: List<HotNewsEntity>,
        reason: RefreshReason
    ): RefreshOutcome {
        val existingIdsList = existingEntities.map { it.id }
        val currentIdsSet = existingIdsList.toSet()
        val seenIdsSet = (preferencesStore.getShownHotArticleIds() + existingIdsList).toSet()
        val forceNetwork = reason != RefreshReason.MANUAL

        val batch = gateway.refreshRecommendedHotFeed(
            limit = 20,
            seenArticleIds = seenIdsSet,
            currentDisplayedIds = currentIdsSet,
            forceNetworkReload = forceNetwork
        ).getOrThrow()

        val bounded = batch.articles.take(20)
        val newIdsList = bounded.map { it.id }
        val nowMillis = slotCalculator.nowZoned().toInstant().toEpochMilli()
        val listChanged = existingIdsList.isEmpty() ||
            (newIdsList != existingIdsList &&
                !(batch.freshRecommendedCount == 0 && !batch.isCycleReset && newIdsList.toSet() == currentIdsSet))

        if (listChanged) {
            val entities = bounded.mapIndexed { index, article ->
                ArticleEntityMapper.toHotEntity(
                    article = article,
                    rankOrder = index,
                    cachedAtMillis = nowMillis
                )
            }
            hotNewsDao.replaceAll(entities)
            if (batch.isCycleReset) {
                preferencesStore.resetShownHotArticleIds(newIdsList)
            } else {
                preferencesStore.appendShownHotArticleIds(newIdsList)
            }
            preferencesStore.recordHotRefresh(nowMillis, bounded.size)
        }

        scheduleNextSlot()
        return RefreshOutcome(
            articleCount = bounded.size,
            freshRecommendedCount = batch.freshRecommendedCount,
            isCycleReset = batch.isCycleReset,
            hasListChanged = listChanged,
            refreshedAtMillis = nowMillis,
            formattedSlot = slotCalculator.formatSlotTime(nowMillis),
            reason = reason
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "hot_news_scheduled_refresh"
        const val WORK_TAG = "hot_news_slot_refresh"
    }
}

class HotNewsRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PulseNewsApplication).container
        return try {
            val outcome = container.hotNewsRefreshScheduler.refreshNow(RefreshReason.BACKGROUND_SCHEDULED)
            if (outcome.isSuccess) Result.success() else Result.retry()
        } finally {
            container.hotNewsRefreshScheduler.scheduleNextSlot()
        }
    }
}
