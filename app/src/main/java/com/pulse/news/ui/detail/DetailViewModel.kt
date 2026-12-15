package com.pulse.news.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pulse.news.data.favorite.FavoriteNewsStore
import com.pulse.news.di.AppContainer
import com.pulse.news.domain.model.NewsArticle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailUiState(
    val article: NewsArticle? = null,
    val isLoading: Boolean = true
)

class DetailViewModel(
    private val articleId: String,
    private val container: AppContainer,
    private val favoriteNewsStore: FavoriteNewsStore
) : ViewModel() {

    private val loadedArticle = MutableStateFlow<NewsArticle?>(null)
    private val isLoading = MutableStateFlow(true)

    init {
        viewModelScope.launch {
            loadedArticle.value = container.resolveArticleById(articleId)
            isLoading.value = false
        }
    }

    val uiState: StateFlow<DetailUiState> = combine(
        loadedArticle,
        favoriteNewsStore.observeFavoriteIds(),
        isLoading
    ) { article, favoriteIds, loading ->
        DetailUiState(
            article = article?.copy(isFavorite = article.id in favoriteIds),
            isLoading = loading
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DetailUiState()
    )

    fun toggleFavorite() {
        val current = uiState.value.article ?: return
        viewModelScope.launch {
            favoriteNewsStore.toggleFavorite(current)
        }
    }

    class Factory(
        private val articleId: String,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DetailViewModel(
                articleId = articleId,
                container = container,
                favoriteNewsStore = container.favoriteNewsStore
            ) as T
        }
    }
}
