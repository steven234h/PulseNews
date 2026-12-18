# Architecture & Deep Modules (Seams)

Pure-frontend, serverless native Android news application (`com.pulse.news`). All network fetching, HTML/RSS/JSON parsing, media sniffing, domain classification, scheduling, and persistence run locally on-device.

## Deep Modules & Seams

1. **`NewsAggregationGateway`** (`com.pulse.news.data.gateway`)
   - **Interface**:
     - `suspend fun fetchTodayHotNews(limit: Int = 20): Result<List<NewsArticle>>`
     - `suspend fun refreshRecommendedHotFeed(limit: Int = 20, seenArticleIds: Set<String> = emptySet(), currentDisplayedIds: Set<String> = emptySet(), forceNetworkReload: Boolean = false): Result<HotFeedRefreshBatch>`
     - `suspend fun searchWebNewsLast30Days(keyword: String): Result<List<NewsArticle>>`
     - `fun streamTodayHotNews(limit: Int = 20): Flow<ProgressiveNewsSnapshot>`
     - `fun streamSearchWebNewsLast30Days(keyword: String): Flow<ProgressiveNewsSnapshot>`
   - **Internal Seam**: `NewsSourceAdapter` (`fetchHot()`, `searchLast30Days(keyword)`).
   - **Production Adapters**:
     - `GlobalDirectRssAdapter` (TechCrunch AI, The Verge AI, WIRED AI, MIT Tech Review, VentureBeat AI, OpenAI, Google DeepMind, Anthropic, NVIDIA, Meta AI, DeepSeek, 通义千问 Qwen, X (Twitter), Hugging Face Blog, 联合国新闻, BBC 中文, 纽约时报中文网, 德国之声, BBC World, CNBC World, France 24)
     - `AiDeveloperCommunityAdapter` (Hacker News Algolia API, Reddit `old.reddit.com` JSON, GitHub Trending + Search API, Hugging Face Daily Papers API, X (Twitter) 30-day search)
     - `GoogleNewsRssAdapter` (US/International World Chinese & English Headlines + `when:30d` search)
     - `BingNewsRssAdapter` (`format=RSS`, `News:Image` & `apiclick.aspx` target URL decoding)
     - `GdeltDocApiAdapter` (`timespan=1m&mode=artlist&format=json`, cancellable 2.5s timeout)
     - `OptionalApiKeySearchAdapter` (Optional user-supplied NewsAPI / GNews / Tavily keys; completely idle when unconfigured)
   - **Invariants**:
     - Strict `[now - 30 days, now]` time window enforcement.
     - Canonical URL + title bigram Dice similarity deduplication preserving richer media.
     - Warm 5-minute candidate pool + background pre-baked translation/media cache + fast-quorum live fetching.

5. **`FavoriteNewsStore`** (`com.pulse.news.data.favorite`)
   - **Interface**:
     - `fun observeFavorites(domainFilter: NewsDomain? = null): Flow<List<NewsArticle>>`
     - `fun observeFavoriteIds(): Flow<Set<String>>`
     - `suspend fun toggleFavorite(article: NewsArticle): Boolean`
     - `suspend fun addFavorite(article: NewsArticle)`
     - `suspend fun removeFavorite(articleId: String): NewsArticle?`
   - **Invariants**:
     - Persists complete article snapshots in Room (`FavoriteNewsEntity`) independently of hot-news cache rotation.

6. **`NewsTranslator`** (`com.pulse.news.data.translation`)
   - **Interface**:
     - `suspend fun translateBatchToChinese(texts: List<String>): List<String>`
     - `suspend fun translateChineseKeywordToEnglish(keyword: String): String?`
     - `suspend fun translateArticlesToChinese(articles: List<NewsArticle>): List<NewsArticle>`
   - **Adapters & UI Bridge**: `MultiEngineNewsTranslator` (Tier-0 optional OpenAI-compatible AI LLM presets for SiliconFlow `Qwen/Qwen2.5-7B-Instruct`, `DeepSeek-V3`, and Alibaba DashScope `qwen-turbo` + optional DeepL Free/Pro API, layered over 3-tier keyless failover: Google Batch JSON + 700ms hedged Microsoft Bing/Edge Web LLM + Youdao/MyMemory fallback, with AI/tech terminology post-polish) and `WebPageTranslationBridge` (`@JavascriptInterface` in-WebView DOM translation supporting `中文译读`, `双语对照`, and `英文原版`).

2. **`MediaMetadataExtractor` & Image Delivery** (`com.pulse.news.data.media`, `com.pulse.news.ui.components`)
   - **Interface**:
     - `suspend fun enrichArticles(articles: List<NewsArticle>, maxConcurrency: Int = 6): List<NewsArticle>`
     - `fun extractFromHtml(articleUrl: String, html: String, existingMedia: NewsMedia = NewsMedia.TextOnly): NewsMedia`
   - **Invariants**:
     - Extracts `og:video:secure_url`, `og:video`, `twitter:player:stream`, `<video src>`, direct `.mp4`/`.m3u8` URLs, `og:image`, `twitter:image`, and article body `<img>` tags (`data-original`, `data-src`, `src`) while filtering icons/logos/trackers and non-image `<media:content>` RSS assets; optimizes WordPress uploads (`?w=720`).
     - `PulseNewsApplication` configures Coil 3 with 25% `MemoryCache` + 120MB `DiskCache`, backed by `ImageUrlFallbackResolver` (`wsrv.nl` global WebP edge proxy fallback) and graceful `TextOnly` collapse for dead URLs.

3. **`DomainClassifier`** (`com.pulse.news.domain.classifier`)
   - **Interface**:
     - `fun classify(title: String, summary: String = "", rawCategories: List<String> = emptyList(), sourceHint: String = "", articleUrl: String = ""): NewsDomain`
   - **Invariants**:
     - Guarantees a non-null `NewsDomain` (`科技·AI`, `财经`, `国际`, `社会`, `娱乐`, `体育`, `汽车`, `健康`, `军事`, `综合`) on 100% of articles.

4. **`HotNewsRefreshScheduler`** (`com.pulse.news.data.scheduler`)
   - **Interface**:
     - `fun scheduleNextSlot()`
     - `suspend fun refreshIfDueOnResume(onFirstArticlesAvailable: () -> Unit = {}): Result<RefreshOutcome>?`
     - `suspend fun refreshNow(reason: RefreshReason): Result<RefreshOutcome>`
     - `suspend fun refreshProgressively(reason: RefreshReason, onFirstArticlesAvailable: () -> Unit = {}): Result<RefreshOutcome>`
     - `suspend fun loadMoreHotNews(pageSize: Int = 15): Result<LoadMoreOutcome>`
   - **Pure Policy Seam**: `RefreshSlotCalculator(clock: Clock)` computes exact delays & due slots for `09:00`, `12:00`, and `19:00` local time.
   - **Adapters**: `HotNewsRefreshWorker` (WorkManager chained background refresh), `BootCompletedReceiver`, `ON_RESUME` foreground compensation, and `ElasticRefreshBox` pull-to-refresh & bottom load-more.
