package com.pulse.news.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pulse.news.domain.model.OptionalApiKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_news_prefs")

/**
 * DataStore persistence for refresh slot timestamps, search history, and optional API keys.
 */
class RefreshPreferencesStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    val lastRefreshTimestampMillis: Flow<Long> = context.pulseDataStore.data.map { prefs ->
        prefs[KEY_LAST_REFRESH_MILLIS] ?: 0L
    }

    val lastRefreshCount: Flow<Int> = context.pulseDataStore.data.map { prefs ->
        prefs[KEY_LAST_REFRESH_COUNT] ?: 0
    }

    val searchHistory: Flow<List<String>> = context.pulseDataStore.data.map { prefs ->
        val raw = prefs[KEY_SEARCH_HISTORY] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    val optionalApiKeys: Flow<OptionalApiKeys> = context.pulseDataStore.data.map { prefs ->
        OptionalApiKeys(
            newsApiKey = prefs[KEY_NEWSAPI_KEY].orEmpty(),
            gNewsToken = prefs[KEY_GNEWS_TOKEN].orEmpty(),
            tavilyApiKey = prefs[KEY_TAVILY_KEY].orEmpty(),
            llmApiBaseUrl = prefs[KEY_LLM_BASE_URL].orEmpty().ifBlank { "https://api.siliconflow.cn/v1" },
            llmApiKey = prefs[KEY_LLM_API_KEY].orEmpty(),
            llmModelName = prefs[KEY_LLM_MODEL_NAME].orEmpty().ifBlank { "Qwen/Qwen2.5-7B-Instruct" },
            deepLApiKey = prefs[KEY_DEEPL_API_KEY].orEmpty()
        )
    }

    suspend fun getLastRefreshTimestampMillis(): Long {
        return lastRefreshTimestampMillis.first()
    }

    suspend fun getShownHotArticleIds(): List<String> {
        val prefs = context.pulseDataStore.data.first()
        val raw = prefs[KEY_SHOWN_HOT_IDS] ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun appendShownHotArticleIds(newIds: List<String>, maxRetained: Int = 240) {
        if (newIds.isEmpty()) return
        context.pulseDataStore.edit { prefs ->
            val current = prefs[KEY_SHOWN_HOT_IDS]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = (current + newIds).distinct().takeLast(maxRetained)
            prefs[KEY_SHOWN_HOT_IDS] = json.encodeToString(updated)
        }
    }

    suspend fun resetShownHotArticleIds(initialIds: List<String>, maxRetained: Int = 240) {
        context.pulseDataStore.edit { prefs ->
            val bounded = initialIds.distinct().takeLast(maxRetained)
            prefs[KEY_SHOWN_HOT_IDS] = json.encodeToString(bounded)
        }
    }

    suspend fun recordHotRefresh(timestampMillis: Long, articleCount: Int) {
        context.pulseDataStore.edit { prefs ->
            prefs[KEY_LAST_REFRESH_MILLIS] = timestampMillis
            prefs[KEY_LAST_REFRESH_COUNT] = articleCount
        }
    }

    suspend fun addSearchHistory(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        context.pulseDataStore.edit { prefs ->
            val current = prefs[KEY_SEARCH_HISTORY]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) }).take(10)
            prefs[KEY_SEARCH_HISTORY] = json.encodeToString(updated)
        }
    }

    suspend fun clearSearchHistory() {
        context.pulseDataStore.edit { prefs ->
            prefs.remove(KEY_SEARCH_HISTORY)
        }
    }

    suspend fun saveOptionalApiKeys(keys: OptionalApiKeys) {
        context.pulseDataStore.edit { prefs ->
            prefs[KEY_NEWSAPI_KEY] = keys.newsApiKey.trim()
            prefs[KEY_GNEWS_TOKEN] = keys.gNewsToken.trim()
            prefs[KEY_TAVILY_KEY] = keys.tavilyApiKey.trim()
            prefs[KEY_LLM_BASE_URL] = keys.llmApiBaseUrl.trim().ifBlank { "https://api.siliconflow.cn/v1" }
            prefs[KEY_LLM_API_KEY] = keys.llmApiKey.trim()
            prefs[KEY_LLM_MODEL_NAME] = keys.llmModelName.trim().ifBlank { "Qwen/Qwen2.5-7B-Instruct" }
            prefs[KEY_DEEPL_API_KEY] = keys.deepLApiKey.trim()
        }
    }

    private companion object {
        val KEY_LAST_REFRESH_MILLIS = longPreferencesKey("last_refresh_timestamp_millis")
        val KEY_LAST_REFRESH_COUNT = intPreferencesKey("last_refresh_count")
        val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history_json")
        val KEY_NEWSAPI_KEY = stringPreferencesKey("optional_newsapi_key")
        val KEY_GNEWS_TOKEN = stringPreferencesKey("optional_gnews_token")
        val KEY_TAVILY_KEY = stringPreferencesKey("optional_tavily_key")
        val KEY_LLM_BASE_URL = stringPreferencesKey("optional_llm_base_url")
        val KEY_LLM_API_KEY = stringPreferencesKey("optional_llm_api_key")
        val KEY_LLM_MODEL_NAME = stringPreferencesKey("optional_llm_model_name")
        val KEY_DEEPL_API_KEY = stringPreferencesKey("optional_deepl_api_key")
        val KEY_SHOWN_HOT_IDS = stringPreferencesKey("shown_hot_article_ids_json")
    }
}
