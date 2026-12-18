package com.pulse.news.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pulse.news.data.favorite.FavoriteNewsStore
import com.pulse.news.data.local.ArticleEntityMapper
import com.pulse.news.data.local.HotNewsDao
import com.pulse.news.data.local.RefreshPreferencesStore
import com.pulse.news.data.scheduler.HotNewsRefreshScheduler
import com.pulse.news.data.scheduler.RefreshOutcome
import com.pulse.news.data.scheduler.RefreshReason
import com.pulse.news.data.scheduler.RefreshSlotCalculator
import com.pulse.news.di.AppContainer
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.OptionalApiKeys
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val articles: List<NewsArticle> = emptyList(),
    val selectedDomain: NewsDomain? = null,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isBackgroundSyncing: Boolean = false,
    val lastRefreshTimeText: String = "",
    val refreshBannerMessage: String? = null,
    val errorMessage: String? = null,
    val optionalApiKeys: OptionalApiKeys = OptionalApiKeys(),
    val scrollToTopVersion: Int = 0,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = true
)

class HomeViewModel(
    private val container: AppContainer,
    private val hotNewsDao: HotNewsDao,
    private val favoriteNewsStore: FavoriteNewsStore,
    private val refreshScheduler: HotNewsRefreshScheduler,
    private val preferencesStore: RefreshPreferencesStore,
    private val slotCalculator: RefreshSlotCalculator = RefreshSlotCalculator()
) : ViewModel() {

    private val selectedDomain = MutableStateFlow<NewsDomain?>(null)
    private val isRefreshing = MutableStateFlow(false)
    private val isBackgroundSyncing = MutableStateFlow(false)
    private val refreshBanner = MutableStateFlow<String?>(null)
    private val errorState = MutableStateFlow<String?>(null)
    private val scrollToTopVersion = MutableStateFlow(0)
    private val isLoadingMore = MutableStateFlow(false)
    private val canLoadMore = MutableStateFlow(true)

    private val articlesFlow = combine(
        hotNewsDao.observeHotNews(),
        favoriteNewsStore.observeFavoriteIds(),
        selectedDomain
    ) { entities, favoriteIds, domain ->
        val mapped = entities
            .map { entity ->
                ArticleEntityMapper.fromHotEntity(
                    entity = entity,
                    isFavorite = entity.id in favoriteIds
                )
            }
        container.indexArticles(mapped)
        val filtered = if (domain == null) mapped else mapped.filter { it.domainTag == domain }
        filtered to mapped.isEmpty()
    }

    val uiState: StateFlow<HomeUiState> = combine(
        articlesFlow,
        selectedDomain,
        isRefreshing,
        isBackgroundSyncing,
        preferencesStore.lastRefreshTimestampMillis,
        refreshBanner,
        errorState,
        preferencesStore.optionalApiKeys,
        scrollToTopVersion,
        isLoadingMore,
        canLoadMore
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val articlesPair = values[0] as Pair<List<NewsArticle>, Boolean>
        val filteredArticles = articlesPair.first
        val isCacheEmpty = articlesPair.second
        val domain = values[1] as NewsDomain?
        val refreshing = values[2] as Boolean
        val bgSyncing = values[3] as Boolean
        val lastRefreshMillis = values[4] as Long
        val banner = values[5] as String?
        val error = values[6] as String?
        val apiKeys = values[7] as OptionalApiKeys
        val topVersion = values[8] as Int
        val loadingMore = values[9] as Boolean
        val moreAvailable = values[10] as Boolean

        val timeText = if (lastRefreshMillis > 0L) {
            "更新于 ${slotCalculator.formatSlotTime(lastRefreshMillis)}"
        } else {
            "每天 09:00 · 12:00 · 19:00 自动更新"
        }

        HomeUiState(
            articles = filteredArticles,
            selectedDomain = domain,
            isInitialLoading = isCacheEmpty && (refreshing || bgSyncing),
            isRefreshing = refreshing,
            isBackgroundSyncing = bgSyncing,
            lastRefreshTimeText = timeText,
            refreshBannerMessage = banner,
            errorMessage = if (filteredArticles.isEmpty()) error else null,
            optionalApiKeys = apiKeys,
            scrollToTopVersion = topVersion,
            isLoadingMore = loadingMore,
            canLoadMore = moreAvailable
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    fun onAppResumed() {
        viewModelScope.launch {
            if (isRefreshing.value || isBackgroundSyncing.value) return@launch
            isBackgroundSyncing.value = true
            val result = refreshScheduler.refreshIfDueOnResume(
                onFirstArticlesAvailable = {
                    isRefreshing.value = false
                }
            )
            isRefreshing.value = false
            isBackgroundSyncing.value = false
            result?.onSuccess { outcome ->
                showBanner(outcome)
                errorState.value = null
            }?.onFailure { err ->
                errorState.value = err.message ?: "网络请求失败"
            }
        }
    }

    fun refreshManually() {
        viewModelScope.launch {
            if (isRefreshing.value || isBackgroundSyncing.value) return@launch
            val startedAt = System.currentTimeMillis()
            canLoadMore.value = true
            isRefreshing.value = true
            isBackgroundSyncing.value = true
            errorState.value = null
            refreshScheduler.refreshProgressively(
                reason = RefreshReason.MANUAL,
                onFirstArticlesAvailable = {
                    isRefreshing.value = false
                }
            ).onSuccess { outcome ->
                val elapsed = System.currentTimeMillis() - startedAt
                if (elapsed < 250L) {
                    delay(250L - elapsed)
                }
                if (outcome.hasListChanged) {
                    scrollToTopVersion.value += 1
                }
                showBanner(outcome)
            }.onFailure { err ->
                errorState.value = err.message ?: "刷新失败，请检查网络连接"
            }
            isRefreshing.value = false
            isBackgroundSyncing.value = false
        }
    }

    fun loadMore() {
        viewModelScope.launch {
            if (isRefreshing.value || isBackgroundSyncing.value || isLoadingMore.value || !canLoadMore.value) {
                return@launch
            }
            isLoadingMore.value = true
            refreshScheduler.loadMoreHotNews(pageSize = 15)
                .onSuccess { outcome ->
                    canLoadMore.value = outcome.hasMore && outcome.addedCount > 0
                }
            isLoadingMore.value = false
        }
    }

    fun selectDomain(domain: NewsDomain?) {
        selectedDomain.value = domain
    }

    fun toggleFavorite(article: NewsArticle) {
        viewModelScope.launch {
            favoriteNewsStore.toggleFavorite(article)
        }
    }

    fun dismissBanner() {
        refreshBanner.value = null
    }

    fun saveOptionalApiKeys(keys: OptionalApiKeys) {
        viewModelScope.launch {
            preferencesStore.saveOptionalApiKeys(keys)
            container.newsTranslator.clearCache()
        }
    }

    private fun showBanner(outcome: RefreshOutcome) {
        refreshBanner.value = when {
            !outcome.hasListChanged -> "暂无更多新资讯，当前已是最新热点"
            outcome.isCycleReset -> "今日新资讯已看完，为您轮换 ${outcome.articleCount} 条精选热点"
            outcome.reason == RefreshReason.MANUAL && outcome.freshRecommendedCount > 0 ->
                "今日热讯推荐引擎为您更新 ${outcome.freshRecommendedCount} 条新内容"
            else -> "已为您更新 ${outcome.articleCount} 条全球热点 · ${outcome.formattedSlot}"
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(
                container = container,
                hotNewsDao = container.database.hotNewsDao(),
                favoriteNewsStore = container.favoriteNewsStore,
                refreshScheduler = container.hotNewsRefreshScheduler,
                preferencesStore = container.preferencesStore
            ) as T
        }
    }
}
