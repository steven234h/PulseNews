package com.pulse.news.data.translation

import com.pulse.news.data.network.fetchUtf8WithTimeout
import com.pulse.news.domain.model.NewsArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

@Serializable
internal data class MyMemoryResponse(
    val responseData: MyMemoryResponseData? = null
)

@Serializable
internal data class MyMemoryResponseData(
    val translatedText: String? = null
)

/**
 * Production keyless translator backed by Youdao Mobile batch endpoint (`m.youdao.com/translate`)
 * with automatic MyMemory REST fallback and in-memory cache.
 */
class YoudaoAndMyMemoryNewsTranslator(
    private val okHttpClient: OkHttpClient,
    private val youdaoUrl: String = "https://m.youdao.com/translate",
    private val myMemoryUrl: String = "https://api.mymemory.translated.net/get"
) : NewsTranslator {

    private val enToZhCache = ConcurrentHashMap<String, String>()
    private val zhToEnCache = ConcurrentHashMap<String, String>()
    private val requestSemaphore = Semaphore(4)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override fun isMostlyEnglish(text: String): Boolean {
        if (text.isBlank()) return false
        var latinCount = 0
        var cjkCount = 0
        for (ch in text) {
            when {
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
                ch in '\u4E00'..'\u9FFF' -> cjkCount++
            }
        }
        return latinCount >= 6 && cjkCount * 2 < latinCount
    }

    override suspend fun translateToChinese(text: String): String {
        val clean = normalizeSingleLine(text)
        if (clean.isEmpty() || !isMostlyEnglish(clean)) return text
        enToZhCache[clean]?.let { return it }
        return translateBatchToChinese(listOf(clean)).firstOrNull() ?: text
    }

    override suspend fun translateBatchToChinese(texts: List<String>): List<String> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()

        val normalizedList = texts.map(::normalizeSingleLine)
        val pendingUnique = normalizedList
            .filter { it.isNotEmpty() && isMostlyEnglish(it) && !enToZhCache.containsKey(it) }
            .distinct()

        if (pendingUnique.isNotEmpty()) {
            supervisorScope {
                pendingUnique.chunked(BATCH_SIZE).map { chunk ->
                    async {
                        val batchMapped = translateChunkViaYoudao(chunk)
                        if (batchMapped != null && batchMapped.size == chunk.size) {
                            chunk.forEachIndexed { idx, source ->
                                val target = batchMapped[idx]
                                if (target.isNotBlank() && target != source) {
                                    enToZhCache[source] = target
                                }
                            }
                        } else {
                            // Line count mismatch or batch error: translate individually with fallback
                            chunk.map { item ->
                                async {
                                    val translated = translateSingleWithFallback(item)
                                    if (translated != null && translated.isNotBlank() && translated != item) {
                                        enToZhCache[item] = translated
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                }.awaitAll()
            }
        }

        texts.mapIndexed { idx, raw ->
            val key = normalizedList[idx]
            if (key.isEmpty() || !isMostlyEnglish(key)) {
                raw
            } else {
                enToZhCache[key] ?: raw
            }
        }
    }

    override suspend fun translateChineseKeywordToEnglish(keyword: String): String? = withContext(Dispatchers.IO) {
        val clean = normalizeSingleLine(keyword)
        if (clean.isEmpty() || !cjkRegex.containsMatchIn(clean)) return@withContext null
        zhToEnCache[clean]?.let { return@withContext it }

        val lines = requestYoudaoLines(clean, type = "ZH_CN2EN", timeoutMs = 3_500L)
        val result = lines?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        if (result != null) {
            zhToEnCache[clean] = result
        }
        result
    }

    override suspend fun translateArticlesToChinese(articles: List<NewsArticle>): List<NewsArticle> {
        if (articles.isEmpty()) return articles
        val inputs = LinkedHashSet<String>()
        for (article in articles) {
            if (isMostlyEnglish(article.title)) inputs.add(article.title)
            if (isMostlyEnglish(article.summary)) inputs.add(article.summary)
        }
        if (inputs.isEmpty()) return articles

        val inputList = inputs.toList()
        val translatedList = translateBatchToChinese(inputList)
        val map = HashMap<String, String>(inputList.size)
        inputList.forEachIndexed { idx, src ->
            map[src] = translatedList.getOrElse(idx) { src }
        }

        return articles.map { article ->
            val zhTitle = map[article.title]?.takeIf { it.isNotBlank() } ?: article.title
            val zhSummary = map[article.summary]?.takeIf { it.isNotBlank() } ?: article.summary
            val titleChanged = zhTitle != article.title
            val summaryChanged = zhSummary != article.summary

            if (!titleChanged && !summaryChanged) {
                article
            } else {
                article.copy(
                    title = zhTitle,
                    summary = zhSummary,
                    originalTitle = article.originalTitle ?: article.title.takeIf { titleChanged },
                    originalSummary = article.originalSummary ?: article.summary.takeIf { summaryChanged }
                )
            }
        }
    }

    private suspend fun translateChunkViaYoudao(chunk: List<String>): List<String>? {
        val joined = chunk.joinToString("\n")
        val lines = requestYoudaoLines(joined, type = "EN2ZH_CN", timeoutMs = 5_000L) ?: return null
        return if (lines.size == chunk.size) lines else null
    }

    private suspend fun translateSingleWithFallback(text: String): String? {
        val youdaoLine = requestYoudaoLines(text, type = "EN2ZH_CN", timeoutMs = 3_800L)?.firstOrNull()
        if (!youdaoLine.isNullOrBlank() && youdaoLine != text) {
            return youdaoLine
        }
        return translateViaMyMemory(text)
    }

    private suspend fun requestYoudaoLines(
        input: String,
        type: String,
        timeoutMs: Long
    ): List<String>? = requestSemaphore.withPermit {
        val body = FormBody.Builder()
            .add("inputtext", input)
            .add("type", type)
            .build()
        val request = Request.Builder()
            .url(youdaoUrl)
            .post(body)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", "https://m.youdao.com/translate")
            .build()

        val html = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = timeoutMs) ?: return@withPermit null
        val doc = Jsoup.parse(html)
        val rawBlock = doc.select("#translateResult li").joinToString("\n") { it.wholeText().trim() }
        if (rawBlock.isBlank()) return@withPermit null
        rawBlock.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private suspend fun translateViaMyMemory(text: String): String? = requestSemaphore.withPermit {
        val encoded = URLEncoder.encode(text.take(450), "UTF-8")
        val url = "$myMemoryUrl?q=$encoded&langpair=en%7Czh-CN"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .build()

        val rawJson = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 4_000L) ?: return@withPermit null
        val parsed = runCatching { json.decodeFromString<MyMemoryResponse>(rawJson) }.getOrNull()
        parsed?.responseData?.translatedText
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.startsWith("MYMEMORY WARNING", ignoreCase = true) }
    }

    private fun normalizeSingleLine(text: String): String {
        return text.replace(Regex("""[\r\n]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private companion object {
        const val BATCH_SIZE = 10
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val cjkRegex = Regex("""[\u4E00-\u9FFF]""")
    }
}
