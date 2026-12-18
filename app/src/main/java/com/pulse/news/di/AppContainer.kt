package com.pulse.news.di

import android.content.Context
import com.pulse.news.data.favorite.FavoriteNewsStore
import com.pulse.news.data.favorite.RoomFavoriteNewsStore
import com.pulse.news.data.gateway.MultiSourceNewsAggregationGateway
import com.pulse.news.data.gateway.NewsAggregationGateway
import com.pulse.news.data.gateway.adapter.AiDeveloperCommunityAdapter
import com.pulse.news.data.gateway.adapter.BingNewsRssAdapter
import com.pulse.news.data.gateway.adapter.GdeltDocApiAdapter
import com.pulse.news.data.gateway.adapter.GlobalDirectRssAdapter
import com.pulse.news.data.gateway.adapter.GoogleNewsRssAdapter
import com.pulse.news.data.gateway.adapter.OptionalApiKeySearchAdapter
import com.pulse.news.data.local.ArticleEntityMapper
import com.pulse.news.data.local.RefreshPreferencesStore
import com.pulse.news.data.local.PulseDatabase
import com.pulse.news.data.media.JsoupMediaMetadataExtractor
import com.pulse.news.data.media.MediaMetadataExtractor
import com.pulse.news.data.network.NetworkClientFactory
import com.pulse.news.data.scheduler.HotNewsRefreshScheduler
import com.pulse.news.data.translation.MultiEngineNewsTranslator
import com.pulse.news.data.translation.NewsTranslator
import com.pulse.news.domain.classifier.DomainClassifier
import com.pulse.news.domain.classifier.KeywordWeightedDomainClassifier
import com.pulse.news.domain.model.NewsArticle
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure manual DI container wiring all deep modules and repositories.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val apiOkHttpClient: OkHttpClient = NetworkClientFactory.createApiOkHttpClient()
    val mediaOkHttpClient: OkHttpClient = NetworkClientFactory.createMediaOkHttpClient()

    val database: PulseDatabase = PulseDatabase.create(appContext)
    val preferencesStore: RefreshPreferencesStore = RefreshPreferencesStore(appContext)

    val domainClassifier: DomainClassifier = KeywordWeightedDomainClassifier()
    val mediaMetadataExtractor: MediaMetadataExtractor = JsoupMediaMetadataExtractor(apiOkHttpClient)
    val newsTranslator: NewsTranslator = MultiEngineNewsTranslator(
        okHttpClient = apiOkHttpClient,
        optionalApiKeysFlow = preferencesStore.optionalApiKeys
    )

    val newsAggregationGateway: NewsAggregationGateway = MultiSourceNewsAggregationGateway(
        adapters = listOf(
            GlobalDirectRssAdapter(apiOkHttpClient),
            AiDeveloperCommunityAdapter(apiOkHttpClient),
            GoogleNewsRssAdapter(apiOkHttpClient),
            BingNewsRssAdapter(apiOkHttpClient),
            GdeltDocApiAdapter(apiOkHttpClient),
            OptionalApiKeySearchAdapter(apiOkHttpClient, preferencesStore.optionalApiKeys)
        ),
        domainClassifier = domainClassifier,
        mediaMetadataExtractor = mediaMetadataExtractor,
        newsTranslator = newsTranslator
    )

    val hotNewsRefreshScheduler: HotNewsRefreshScheduler = HotNewsRefreshScheduler(
        context = appContext,
        gateway = newsAggregationGateway,
        hotNewsDao = database.hotNewsDao(),
        preferencesStore = preferencesStore
    )

    val favoriteNewsStore: FavoriteNewsStore = RoomFavoriteNewsStore(
        favoriteNewsDao = database.favoriteNewsDao()
    )

    private val articleLookupCache = ConcurrentHashMap<String, NewsArticle>()

    fun indexArticles(articles: List<NewsArticle>) {
        articles.forEach { articleLookupCache[it.id] = it }
    }

    suspend fun resolveArticleById(articleId: String): NewsArticle? {
        articleLookupCache[articleId]?.let { return it }
        favoriteNewsStore.findById(articleId)?.let {
            articleLookupCache[articleId] = it
            return it
        }
        database.hotNewsDao().findById(articleId)?.let { entity ->
            val mapped = ArticleEntityMapper.fromHotEntity(entity)
            articleLookupCache[articleId] = mapped
            return mapped
        }
        return null
    }
}
