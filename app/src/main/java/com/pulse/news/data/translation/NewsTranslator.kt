package com.pulse.news.data.translation

import com.pulse.news.domain.model.NewsArticle

/**
 * Deep module interface for on-client, zero-key news translation (EN -> Simplified Chinese)
 * and bilingual search keyword expansion (ZH -> EN).
 */
interface NewsTranslator {
    fun isMostlyEnglish(text: String): Boolean
    suspend fun translateToChinese(text: String): String
    suspend fun translateBatchToChinese(texts: List<String>): List<String>
    suspend fun translateChineseKeywordToEnglish(keyword: String): String?
    suspend fun translateArticlesToChinese(articles: List<NewsArticle>): List<NewsArticle>
    fun clearCache() {}

    object NoOp : NewsTranslator {
        override fun isMostlyEnglish(text: String): Boolean = false
        override suspend fun translateToChinese(text: String): String = text
        override suspend fun translateBatchToChinese(texts: List<String>): List<String> = texts
        override suspend fun translateChineseKeywordToEnglish(keyword: String): String? = null
        override suspend fun translateArticlesToChinese(articles: List<NewsArticle>): List<NewsArticle> = articles
    }
}
