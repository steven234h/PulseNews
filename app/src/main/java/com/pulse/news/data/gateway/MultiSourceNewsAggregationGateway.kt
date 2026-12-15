package com.pulse.news.data.gateway

import com.pulse.news.data.gateway.adapter.AiDeveloperCommunityAdapter
import com.pulse.news.data.gateway.adapter.GlobalDirectRssAdapter
import com.pulse.news.data.gateway.adapter.NewsSourceAdapter
import com.pulse.news.data.gateway.adapter.RawNewsItem
import com.pulse.news.data.gateway.util.ArticleDeduplicator
import com.pulse.news.data.gateway.util.NewsDateParser
import com.pulse.news.data.media.MediaMetadataExtractor
import com.pulse.news.data.translation.NewsTranslator
import com.pulse.news.domain.classifier.DomainClassifier
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Production implementation of [NewsAggregationGateway].
 * Streams fast sources immediately, preserves source diversity across AI Labs / AI Media /
 * Developer Communities / Global News, translates English titles & summaries to Simplified Chinese,
 * and enriches OpenGraph media asynchronously.
 */
class MultiSourceNewsAggregationGateway(
    private val adapters: List<NewsSourceAdapter>,
    private val domainClassifier: DomainClassifier,
    private val mediaMetadataExtractor: MediaMetadataExtractor,
    private val newsTranslator: NewsTranslator = NewsTranslator.NoOp,
    private val clockMillisProvider: () -> Long = { System.currentTimeMillis() }
) : NewsAggregationGateway {

    private val poolMutex = Mutex()
    private var cachedRawPool: List<RawNewsItem> = emptyList()
    private var cachedPoolTimestampMillis: Long = 0L
    private val readyArticlesCache = ConcurrentHashMap<String, NewsArticle>()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private suspend fun updateCachedPool(rawItems: List<RawNewsItem>, timestampMillis: Long) {
        if (rawItems.isEmpty()) return
        poolMutex.withLock {
            cachedRawPool = rawItems
            cachedPoolTimestampMillis = timestampMillis
        }
    }

    override suspend fun fetchTodayHotNews(limit: Int): Result<List<NewsArticle>> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 20)
        val nowMillis = clockMillisProvider()

        val rawItems = supervisorScope {
            adapters.map { adapter ->
                async { runCatching { adapter.fetchHot() }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }

        if (rawItems.isEmpty()) {
            return@withContext Result.failure(IOException("无法获取全球热点新闻，请检查网络连接后重试"))
        }

        updateCachedPool(rawItems, nowMillis)
        val topArticles = rankAndCapHot(rawItems, nowMillis, safeLimit)
        val prepared = prepareArticlesFast(topArticles, mediaTimeoutMs = 1_200L)
        Result.success(prepared)
    }

    override suspend fun refreshRecommendedHotFeed(
        limit: Int,
        seenArticleIds: Set<String>,
        currentDisplayedIds: Set<String>,
        forceNetworkReload: Boolean
    ): Result<HotFeedRefreshBatch> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 20)
        val nowMillis = clockMillisProvider()

        val warmRawSnapshot = poolMutex.withLock {
            val poolAge = nowMillis - cachedPoolTimestampMillis
            if (!forceNetworkReload && cachedRawPool.isNotEmpty() && poolAge in 0L..CANDIDATE_POOL_TTL_MILLIS) {
                cachedRawPool
            } else {
                null
            }
        }

        val warmCandidates = warmRawSnapshot
            ?.let { raw -> ArticleDeduplicator.deduplicate(mapAndFilterWindow(raw, nowMillis)) }
            ?.takeIf { candidates ->
                candidates.count { it.id !in seenArticleIds && it.id !in currentDisplayedIds } >= safeLimit
            }

        val allCandidates = if (warmCandidates != null) {
            warmCandidates
        } else {
            val fetchedRaw = fetchRawPoolWithFastQuorum(
                seenIds = seenArticleIds,
                currentIds = currentDisplayedIds,
                targetUnseen = safeLimit,
                nowMillis = nowMillis
            )
            val rawToUse = if (fetchedRaw.isNotEmpty()) {
                fetchedRaw
            } else {
                poolMutex.withLock { cachedRawPool }
            }
            if (rawToUse.isEmpty()) {
                return@withContext Result.failure(IOException("无法获取全球热点新闻，请检查网络连接后重试"))
            }
            ArticleDeduplicator.deduplicate(mapAndFilterWindow(rawToUse, nowMillis))
        }

        if (allCandidates.isEmpty()) {
            return@withContext Result.failure(IOException("无法获取全球热点新闻，请检查网络连接后重试"))
        }

        val unseen = allCandidates.filter { it.id !in seenArticleIds && it.id !in currentDisplayedIds }
        val seenNotOnScreen = allCandidates.filter { it.id in seenArticleIds && it.id !in currentDisplayedIds }
        val onScreen = allCandidates.filter { it.id in currentDisplayedIds }

        val chosen: List<NewsArticle>
        val freshCount: Int
        val cycleReset: Boolean

        when {
            unseen.size >= safeLimit -> {
                chosen = diversifyCandidates(unseen, nowMillis, safeLimit, boostBreaking = true)
                freshCount = chosen.size
                cycleReset = false
            }

            unseen.isNotEmpty() -> {
                val topUnseen = diversifyCandidates(unseen, nowMillis, unseen.size, boostBreaking = true)
                val remaining = safeLimit - topUnseen.size
                val fillerSource = if (seenNotOnScreen.size >= remaining) seenNotOnScreen else (seenNotOnScreen + onScreen)
                val fillers = diversifyCandidates(fillerSource, nowMillis, remaining, boostBreaking = false)
                chosen = (topUnseen + fillers).distinctBy { it.id }.take(safeLimit)
                freshCount = topUnseen.size
                cycleReset = false
            }

            seenNotOnScreen.isNotEmpty() -> {
                val rotated = diversifyCandidates(seenNotOnScreen, nowMillis, safeLimit, boostBreaking = true)
                val fillers = if (rotated.size < safeLimit) {
                    diversifyCandidates(onScreen, nowMillis, safeLimit - rotated.size, boostBreaking = false)
                } else {
                    emptyList()
                }
                chosen = (rotated + fillers).distinctBy { it.id }.take(safeLimit)
                freshCount = 0
                cycleReset = true
            }

            else -> {
                chosen = diversifyCandidates(onScreen, nowMillis, safeLimit, boostBreaking = false)
                freshCount = 0
                cycleReset = false
            }
        }

        if (freshCount == 0 && !cycleReset && currentDisplayedIds.isNotEmpty() &&
            chosen.map { it.id }.toSet() == currentDisplayedIds
        ) {
            return@withContext Result.success(
                HotFeedRefreshBatch(articles = chosen, freshRecommendedCount = 0, isCycleReset = false)
            )
        }

        val prepared = prepareArticlesFast(chosen, mediaTimeoutMs = 1_000L)
        triggerBackgroundPrebake(seenArticleIds + currentDisplayedIds + prepared.map { it.id })
        Result.success(
            HotFeedRefreshBatch(
                articles = prepared,
                freshRecommendedCount = freshCount,
                isCycleReset = cycleReset
            )
        )
    }

    private suspend fun fetchRawPoolWithFastQuorum(
        seenIds: Set<String>,
        currentIds: Set<String>,
        targetUnseen: Int,
        nowMillis: Long
    ): List<RawNewsItem> {
        if (adapters.isEmpty()) return emptyList()
        val collectMutex = Mutex()
        val collected = ArrayList<RawNewsItem>()
        val quorumReady = CompletableDeferred<Unit>()
        val remainingAdapters = AtomicInteger(adapters.size)
        val startNano = System.nanoTime()

        suspend fun onBatch(batch: List<RawNewsItem>) {
            if (batch.isEmpty()) return
            val snapshot = collectMutex.withLock {
                collected.addAll(batch)
                collected.toList()
            }
            updateCachedPool(snapshot, nowMillis)
            if (!quorumReady.isCompleted &&
                snapshot.size >= 45 &&
                (System.nanoTime() - startNano) >= 1_200_000_000L
            ) {
                val dedup = ArticleDeduplicator.deduplicate(mapAndFilterWindow(snapshot, nowMillis))
                if (dedup.count { it.id !in seenIds && it.id !in currentIds } >= targetUnseen) {
                    quorumReady.complete(Unit)
                }
            }
        }

        for (adapter in adapters) {
            backgroundScope.launch {
                try {
                    when (adapter) {
                        is GlobalDirectRssAdapter -> adapter.streamHotFeeds().collect { onBatch(it) }
                        is AiDeveloperCommunityAdapter -> adapter.streamCommunityFeeds().collect { onBatch(it) }
                        else -> onBatch(runCatching { adapter.fetchHot() }.getOrDefault(emptyList()))
                    }
                } finally {
                    val left = remainingAdapters.decrementAndGet()
                    if (left == 0) {
                        val finalSnapshot = collectMutex.withLock { collected.toList() }
                        updateCachedPool(finalSnapshot, nowMillis)
                        quorumReady.complete(Unit)
                        triggerBackgroundPrebake(seenIds + currentIds)
                    }
                }
            }
        }

        val timerJob = backgroundScope.launch {
            delay(1_600L)
            if (!quorumReady.isCompleted) {
                val snapshot = collectMutex.withLock { collected.toList() }
                if (snapshot.isNotEmpty()) {
                    val dedup = ArticleDeduplicator.deduplicate(mapAndFilterWindow(snapshot, nowMillis))
                    if (dedup.count { it.id !in seenIds && it.id !in currentIds } >= targetUnseen) {
                        quorumReady.complete(Unit)
                        return@launch
                    }
                }
            }
            delay(900L)
            if (!quorumReady.isCompleted) {
                val hasAny = collectMutex.withLock { collected.isNotEmpty() }
                if (hasAny) {
                    quorumReady.complete(Unit)
                }
            }
        }

        quorumReady.await()
        timerJob.cancel()
        return collectMutex.withLock { collected.toList() }
    }

    private suspend fun prepareArticlesFast(
        articles: List<NewsArticle>,
        mediaTimeoutMs: Long = 1_000L
    ): List<NewsArticle> = supervisorScope {
        if (articles.isEmpty()) return@supervisorScope emptyList()
        val missing = articles.filter { !readyArticlesCache.containsKey(it.id) }
        if (missing.isEmpty()) {
            return@supervisorScope articles.map { readyArticlesCache[it.id] ?: it }
        }

        val translatedDeferred = async {
            runCatching { newsTranslator.translateArticlesToChinese(missing) }.getOrDefault(missing)
        }
        val enrichedDeferred = async {
            val targets = missing.filter { it.media == NewsMedia.TextOnly }.take(6)
            if (targets.isEmpty()) {
                emptyMap()
            } else {
                withTimeoutOrNull(mediaTimeoutMs) {
                    mediaMetadataExtractor.enrichArticles(targets, maxConcurrency = 6)
                }?.associateBy { it.id }.orEmpty()
            }
        }

        val translatedList = translatedDeferred.await()
        val enrichedMap = enrichedDeferred.await()
        translatedList.forEach { item ->
            val media = enrichedMap[item.id]?.media ?: item.media
            val merged = item.copy(media = media)
            readyArticlesCache[merged.id] = merged
        }
        articles.map { readyArticlesCache[it.id] ?: it }
    }

    private fun triggerBackgroundPrebake(excludeIds: Set<String>) {
        backgroundScope.launch {
            val raw = poolMutex.withLock { cachedRawPool }
            if (raw.isEmpty()) return@launch
            val now = clockMillisProvider()
            val candidates = ArticleDeduplicator.deduplicate(mapAndFilterWindow(raw, now))
            val toPrebake = diversifyCandidates(
                candidates = candidates.filter { it.id !in excludeIds && !readyArticlesCache.containsKey(it.id) },
                nowMillis = now,
                limit = 40,
                boostBreaking = true
            )
            for (chunk in toPrebake.chunked(20)) {
                prepareArticlesFast(chunk, mediaTimeoutMs = 2_200L)
            }
        }
    }

    override suspend fun searchWebNewsLast30Days(keyword: String): Result<List<NewsArticle>> = withContext(Dispatchers.IO) {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val nowMillis = clockMillisProvider()
        val englishKeyword = newsTranslator.translateChineseKeywordToEnglish(cleanKeyword)
            ?.takeIf { !it.equals(cleanKeyword, ignoreCase = true) }

        val queries = listOfNotNull(cleanKeyword, englishKeyword).distinct()
        val rawItems = supervisorScope {
            queries.flatMap { q ->
                adapters.map { adapter ->
                    async { runCatching { adapter.searchLast30Days(q) }.getOrDefault(emptyList()) }
                }
            }.awaitAll().flatten()
        }

        val ranked = rankSearchResults(rawItems, queries, nowMillis)
        val enriched = enrichTextOnlySubset(ranked, maxToEnrich = 6)
        val translated = newsTranslator.translateArticlesToChinese(enriched)
        Result.success(translated)
    }

    override fun streamTodayHotNews(limit: Int): Flow<ProgressiveNewsSnapshot> = channelFlow {
        val safeLimit = limit.coerceIn(1, 20)
        val nowMillis = clockMillisProvider()
        val accumulated = ArrayList<RawNewsItem>()
        val mutex = Mutex()
        val translatedById = ConcurrentHashMap<String, NewsArticle>()
        var currentTop: List<NewsArticle> = emptyList()

        suspend fun translateWithCache(articles: List<NewsArticle>): List<NewsArticle> {
            val needTranslation = articles.filter { !translatedById.containsKey(it.id) }
            if (needTranslation.isNotEmpty()) {
                val translated = newsTranslator.translateArticlesToChinese(needTranslation)
                translated.forEach { translatedById[it.id] = it }
            }
            return articles.map { translatedById[it.id] ?: it }
        }

        suspend fun publishBatch(incoming: List<RawNewsItem>, stillSyncing: Boolean) {
            if (incoming.isEmpty()) return
            val snapshot = mutex.withLock {
                accumulated.addAll(incoming)
                currentTop = rankAndCapHot(accumulated, nowMillis, safeLimit)
                currentTop
            }
            if (snapshot.isNotEmpty()) {
                val localized = translateWithCache(snapshot)
                send(ProgressiveNewsSnapshot(articles = localized, isStillSyncing = stillSyncing))
            }
        }

        supervisorScope {
            for (adapter in adapters) {
                when (adapter) {
                    is GlobalDirectRssAdapter -> {
                        launch(Dispatchers.IO) {
                            adapter.streamHotFeeds().collect { feedBatch ->
                                publishBatch(feedBatch, stillSyncing = true)
                            }
                        }
                    }

                    is AiDeveloperCommunityAdapter -> {
                        launch(Dispatchers.IO) {
                            adapter.streamCommunityFeeds().collect { communityBatch ->
                                publishBatch(communityBatch, stillSyncing = true)
                            }
                        }
                    }

                    else -> {
                        launch(Dispatchers.IO) {
                            val batch = runCatching { adapter.fetchHot() }.getOrDefault(emptyList())
                            publishBatch(batch, stillSyncing = true)
                        }
                    }
                }
            }
        }

        val (rawSnapshot, snapshotAfterFetch) = mutex.withLock {
            accumulated.toList() to currentTop
        }
        updateCachedPool(rawSnapshot, nowMillis)
        if (snapshotAfterFetch.isEmpty()) {
            throw IOException("无法获取全球热点新闻，请检查网络连接后重试")
        }

        val localizedBase = translateWithCache(snapshotAfterFetch)
        localizedBase.forEach { readyArticlesCache[it.id] = it }
        val textOnlyTargets = localizedBase.filter { it.media == NewsMedia.TextOnly }.take(8)
        if (textOnlyTargets.isNotEmpty()) {
            var working = localizedBase
            for (chunk in textOnlyTargets.chunked(4)) {
                val enrichedChunk = mediaMetadataExtractor.enrichArticles(chunk, maxConcurrency = 4)
                val byId = enrichedChunk.associateBy { it.id }
                working = working.map { current ->
                    val updated = byId[current.id] ?: current
                    translatedById[updated.id] = updated
                    readyArticlesCache[updated.id] = updated
                    updated
                }
                send(ProgressiveNewsSnapshot(articles = working, isStillSyncing = true))
            }
            triggerBackgroundPrebake(working.map { it.id }.toSet())
            send(ProgressiveNewsSnapshot(articles = working, isStillSyncing = false))
        } else {
            triggerBackgroundPrebake(localizedBase.map { it.id }.toSet())
            send(ProgressiveNewsSnapshot(articles = localizedBase, isStillSyncing = false))
        }
    }

    override fun streamSearchWebNewsLast30Days(keyword: String): Flow<ProgressiveNewsSnapshot> = channelFlow {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) {
            send(ProgressiveNewsSnapshot(emptyList(), isStillSyncing = false))
            return@channelFlow
        }

        val nowMillis = clockMillisProvider()
        val englishKeyword = newsTranslator.translateChineseKeywordToEnglish(cleanKeyword)
            ?.takeIf { !it.equals(cleanKeyword, ignoreCase = true) }
        val queries = listOfNotNull(cleanKeyword, englishKeyword).distinct()

        val accumulated = ArrayList<RawNewsItem>()
        val mutex = Mutex()
        val translatedById = ConcurrentHashMap<String, NewsArticle>()
        var currentRanked: List<NewsArticle> = emptyList()

        suspend fun translateWithCache(articles: List<NewsArticle>): List<NewsArticle> {
            val needTranslation = articles.filter { !translatedById.containsKey(it.id) }
            if (needTranslation.isNotEmpty()) {
                val translated = newsTranslator.translateArticlesToChinese(needTranslation)
                translated.forEach { translatedById[it.id] = it }
            }
            return articles.map { translatedById[it.id] ?: it }
        }

        supervisorScope {
            for (q in queries) {
                for (adapter in adapters) {
                    launch(Dispatchers.IO) {
                        val batch = runCatching { adapter.searchLast30Days(q) }.getOrDefault(emptyList())
                        if (batch.isNotEmpty()) {
                            val snapshot = mutex.withLock {
                                accumulated.addAll(batch)
                                currentRanked = rankSearchResults(accumulated, queries, nowMillis)
                                currentRanked
                            }
                            if (snapshot.isNotEmpty()) {
                                val localized = translateWithCache(snapshot)
                                send(ProgressiveNewsSnapshot(articles = localized, isStillSyncing = true))
                            }
                        }
                    }
                }
            }
        }

        val finalBeforeEnrich = mutex.withLock { currentRanked }
        if (finalBeforeEnrich.isEmpty()) {
            send(ProgressiveNewsSnapshot(articles = emptyList(), isStillSyncing = false))
            return@channelFlow
        }

        val localizedBase = translateWithCache(finalBeforeEnrich)
        val textOnlyTargets = localizedBase.filter { it.media == NewsMedia.TextOnly }.take(8)
        if (textOnlyTargets.isNotEmpty()) {
            var working = localizedBase
            for (chunk in textOnlyTargets.chunked(4)) {
                val enrichedChunk = mediaMetadataExtractor.enrichArticles(chunk, maxConcurrency = 4)
                val byId = enrichedChunk.associateBy { it.id }
                working = working.map { current ->
                    val updated = byId[current.id] ?: current
                    translatedById[updated.id] = updated
                    updated
                }
                send(ProgressiveNewsSnapshot(articles = working, isStillSyncing = true))
            }
            send(ProgressiveNewsSnapshot(articles = working, isStillSyncing = false))
        } else {
            send(ProgressiveNewsSnapshot(articles = localizedBase, isStillSyncing = false))
        }
    }

    private suspend fun enrichTextOnlySubset(
        articles: List<NewsArticle>,
        maxToEnrich: Int
    ): List<NewsArticle> {
        val candidates = articles.filter { it.media == NewsMedia.TextOnly }.take(maxToEnrich)
        if (candidates.isEmpty()) return articles
        val enrichedMap = mediaMetadataExtractor.enrichArticles(candidates, maxConcurrency = 6)
            .associateBy { it.id }
        return articles.map { enrichedMap[it.id] ?: it }
    }

    private fun rankAndCapHot(
        rawItems: List<RawNewsItem>,
        nowMillis: Long,
        limit: Int
    ): List<NewsArticle> {
        val mapped = mapAndFilterWindow(rawItems, nowMillis)
        val deduplicated = ArticleDeduplicator.deduplicate(mapped)
        return diversifyCandidates(deduplicated, nowMillis, limit, boostBreaking = false)
    }

    private fun diversifyCandidates(
        candidates: List<NewsArticle>,
        nowMillis: Long,
        limit: Int,
        boostBreaking: Boolean
    ): List<NewsArticle> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        return candidates
            .groupBy { it.sourceName }
            .values
            .flatMap { group ->
                group.sortedByDescending { candidateScore(it, nowMillis, boostBreaking) }
                    .mapIndexed { rankInSource, article ->
                        val diversityAdjustment = when (rankInSource) {
                            0 -> 18.0
                            1 -> 6.0
                            else -> -12.0 * rankInSource
                        }
                        article to (candidateScore(article, nowMillis, boostBreaking) + diversityAdjustment)
                    }
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
    }

    private fun candidateScore(
        article: NewsArticle,
        nowMillis: Long,
        boostBreaking: Boolean
    ): Double {
        val breakingBonus = if (boostBreaking && (nowMillis - article.publishedAtMillis) in 0L..(3 * 3_600_000L)) {
            22.0
        } else {
            0.0
        }
        return hotScore(article, nowMillis) + breakingBonus
    }

    private fun rankSearchResults(
        rawItems: List<RawNewsItem>,
        queries: List<String>,
        nowMillis: Long
    ): List<NewsArticle> {
        val mapped = mapAndFilterWindow(rawItems, nowMillis)
        val deduplicated = ArticleDeduplicator.deduplicate(mapped)
        return deduplicated
            .sortedByDescending { searchRelevanceScore(it, queries, nowMillis) }
            .take(40)
    }

    private fun mapAndFilterWindow(rawItems: List<RawNewsItem>, nowMillis: Long): List<NewsArticle> {
        return rawItems.mapNotNull { raw ->
            val validTimestamp = NewsDateParser.clampWithinLast30DaysOrNull(raw.publishedAtMillis, nowMillis)
                ?: return@mapNotNull null
            val title = raw.title.trim()
            val url = raw.articleUrl.trim()
            if (title.isBlank() || !url.startsWith("http")) return@mapNotNull null

            val domainTag = domainClassifier.classify(
                title = title,
                summary = raw.summary,
                rawCategories = raw.rawCategories,
                sourceHint = raw.sourceName,
                articleUrl = url
            )

            NewsArticle(
                id = ArticleDeduplicator.stableId(url, title),
                title = title,
                summary = raw.summary.trim().ifBlank { title },
                sourceName = raw.sourceName.trim().ifBlank { "Global News" },
                publishedAtMillis = validTimestamp,
                articleUrl = url,
                domainTag = domainTag,
                media = raw.toInitialMedia(),
                isFavorite = false
            )
        }
    }

    private fun hotScore(article: NewsArticle, nowMillis: Long): Double {
        val ageHours = ((nowMillis - article.publishedAtMillis).coerceAtLeast(0L)) / 3_600_000.0
        val recencyScore = 100.0 / (1.0 + ageHours * 0.25)
        val mediaBonus = when (article.media) {
            is NewsMedia.Video -> 14.0
            is NewsMedia.ThreeImages -> 10.0
            is NewsMedia.SingleImage -> 6.0
            NewsMedia.TextOnly -> 0.0
        }
        return recencyScore + mediaBonus
    }

    private fun searchRelevanceScore(article: NewsArticle, queries: List<String>, nowMillis: Long): Double {
        val tokens = queries
            .flatMap { it.lowercase().split(Regex("""\s+""")) }
            .filter { it.isNotBlank() }
            .distinct()
        val titleLower = "${article.title} ${article.originalTitle.orEmpty()}".lowercase()
        val summaryLower = "${article.summary} ${article.originalSummary.orEmpty()}".lowercase()

        var matchScore = 0.0
        for (token in tokens) {
            if (titleLower.contains(token)) matchScore += 35.0
            if (summaryLower.contains(token)) matchScore += 12.0
        }
        val ageDays = ((nowMillis - article.publishedAtMillis).coerceAtLeast(0L)) / 86_400_000.0
        val recencyScore = 30.0 * (1.0 - (ageDays / 30.0).coerceIn(0.0, 1.0))
        return matchScore + recencyScore
    }

    private companion object {
        const val CANDIDATE_POOL_TTL_MILLIS = 300_000L
    }
}
