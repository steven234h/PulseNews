package com.pulse.news.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pulse.news.data.favorite.FavoriteNewsStore
import com.pulse.news.di.AppContainer
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FavoritesUiState(
    val favorites: List<NewsArticle> = emptyList(),
    val selectedDomain: NewsDomain? = null
)

class FavoritesViewModel(
    private val container: AppContainer,
    private val favoriteNewsStore: FavoriteNewsStore
) : ViewModel() {

    private val selectedDomain = MutableStateFlow<NewsDomain?>(null)
    private val _undoEvents = MutableSharedFlow<NewsArticle>(extraBufferCapacity = 4)
    val undoEvents: SharedFlow<NewsArticle> = _undoEvents.asSharedFlow()

    private val favoritesFlow = selectedDomain.flatMapLatest { domain ->
        favoriteNewsStore.observeFavorites(domain)
    }

    val uiState: StateFlow<FavoritesUiState> = combine(
        favoritesFlow,
        selectedDomain
    ) { items, domain ->
        container.indexArticles(items)
        FavoritesUiState(
            favorites = items,
            selectedDomain = domain
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FavoritesUiState()
    )

    fun selectDomain(domain: NewsDomain?) {
        selectedDomain.value = domain
    }

    fun removeFavoriteWithUndo(article: NewsArticle) {
        viewModelScope.launch {
            val removed = favoriteNewsStore.removeFavorite(article.id) ?: article
            _undoEvents.tryEmit(removed)
        }
    }

    fun restoreFavorite(article: NewsArticle) {
        viewModelScope.launch {
            favoriteNewsStore.addFavorite(article)
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FavoritesViewModel(
                container = container,
                favoriteNewsStore = container.favoriteNewsStore
            ) as T
        }
    }
}
