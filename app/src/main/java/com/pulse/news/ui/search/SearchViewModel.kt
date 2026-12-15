package com.pulse.news.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pulse.news.data.favorite.FavoriteNewsStore
import com.pulse.news.data.gateway.NewsAggregationGateway
import com.pulse.news.data.local.RefreshPreferencesStore
import com.pulse.news.di.AppContainer
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val selectedDomain: NewsDomain? = null,
    val results: List<NewsArticle> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val errorMessage: String? = null
)

class SearchViewModel(
    private val container: AppContainer,
    private val gateway: NewsAggregationGateway,
    private val favoriteNewsStore: FavoriteNewsStore,
    private val preferencesStore: RefreshPreferencesStore
) : ViewModel() {

    private val queryInput = MutableStateFlow("")
    private val submittedQuery = MutableStateFlow("")
    private val isSearching = MutableStateFlow(false)
    private val hasSearched = MutableStateFlow(false)
    private val selectedDomain = MutableStateFlow<NewsDomain?>(null)
    private val rawResults = MutableStateFlow<List<NewsArticle>>(emptyList())
    private val errorMessage = MutableStateFlow<String?>(null)
    private var searchJob: Job? = null

    private val filteredResultsFlow = combine(
        rawResults,
        favoriteNewsStore.observeFavoriteIds(),
        selectedDomain
    ) { items, favoriteIds, domain ->
        val synced = items.map { it.copy(isFavorite = it.id in favoriteIds) }
        container.indexArticles(synced)
        if (domain == null) synced else synced.filter { it.domainTag == domain }
    }

    val uiState: StateFlow<SearchUiState> = combine(
        queryInput,
        submittedQuery,
        isSearching,
        hasSearched,
        selectedDomain,
        filteredResultsFlow,
        preferencesStore.searchHistory,
        errorMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        SearchUiState(
            query = values[0] as String,
            submittedQuery = values[1] as String,
            isSearching = values[2] as Boolean,
            hasSearched = values[3] as Boolean,
            selectedDomain = values[4] as NewsDomain?,
            results = values[5] as List<NewsArticle>,
            searchHistory = values[6] as List<String>,
            errorMessage = values[7] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SearchUiState()
    )

    fun onQueryChanged(newQuery: String) {
        queryInput.value = newQuery
    }

    fun submitSearch(keyword: String = queryInput.value) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        queryInput.value = clean
        submittedQuery.value = clean
        selectedDomain.value = null
        hasSearched.value = true
        errorMessage.value = null
        rawResults.value = emptyList()

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            isSearching.value = true
            preferencesStore.addSearchHistory(clean)
            gateway.streamSearchWebNewsLast30Days(clean)
                .catch { err ->
                    errorMessage.value = err.message ?: "搜索失败，请稍后重试"
                    isSearching.value = false
                }
                .collect { snapshot ->
                    rawResults.value = snapshot.articles
                    isSearching.value = snapshot.isStillSyncing
                }
            isSearching.value = false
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

    fun clearHistory() {
        viewModelScope.launch {
            preferencesStore.clearSearchHistory()
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SearchViewModel(
                container = container,
                gateway = container.newsAggregationGateway,
                favoriteNewsStore = container.favoriteNewsStore,
                preferencesStore = container.preferencesStore
            ) as T
        }
    }
}
