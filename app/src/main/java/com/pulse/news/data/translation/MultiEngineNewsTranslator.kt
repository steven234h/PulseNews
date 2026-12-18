package com.pulse.news.data.translation

import com.pulse.news.data.network.await
import com.pulse.news.data.network.fetchUtf8WithTimeout
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.OptionalApiKeys
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Serializable
internal data class BingTranslateResponseItem(
    val translations: List<BingTranslationText> = emptyList()
)

@Serializable
internal data class BingTranslationText(
    val text: String? = null
)

@Serializable
internal data class OpenAiChatRequest(
    val model: String,
    val temperature: Double = 0.2,
    val messages: List<OpenAiChatMessage>
)

@Serializable
internal data class OpenAiChatMessage(
    val role: String,
    val content: String
)

@Serializable
internal data class OpenAiChatResponse(
    val choices: List<OpenAiChatChoice> = emptyList()
)

@Serializable
internal data class OpenAiChatChoice(
    val message: OpenAiChatMessage? = null
)

@Serializable
internal data class DeepLTranslateRequest(
    val text: List<String>,
    val target_lang: String
)

@Serializable
internal data class DeepLTranslateResponse(
    val translations: List<DeepLTranslationEntry> = emptyList()
)

@Serializable
internal data class DeepLTranslationEntry(
    val text: String = ""
)

/**
 * Multi-tier news translator:
 * 0a) Optional OpenAI-compatible AI LLM editorial translator (SiliconFlow / DeepSeek / Qwen / custom)
 * 0b) Optional DeepL API Free/Pro translator
 * 1) Keyless Google Translate GTX / Chrome JSON batch API (5-min circuit breaker on unreachable/429)
 * 2) Keyless 700ms-hedged Microsoft Bing/Edge Web LLM translator (`cn.bing.com` / `/ttranslatev3`)
 * 3) Youdao Mobile + MyMemory fallback, with AI/Tech terminology post-cleanup for zero-key results
 */
class MultiEngineNewsTranslator(
    private val okHttpClient: OkHttpClient,
    private val googleGtxUrl: String = "https://translate.googleapis.com/translate_a/t",
    private val googleMirrorUrl: String = "https://clients5.google.com/translate_a/t",
    private val bingTranslatorPageUrl: String = "https://cn.bing.com/translator",
    private val youdaoUrl: String = "https://m.youdao.com/translate",
    private val myMemoryUrl: String = "https://api.mymemory.translated.net/get",
    private val optionalApiKeysFlow: Flow<OptionalApiKeys>? = null,
    private val deepLFreeUrl: String = "https://api-free.deepl.com/v2/translate",
    private val deepLProUrl: String = "https://api.deepl.com/v2/translate",
    private val clockMillis: () -> Long = System::currentTimeMillis
) : NewsTranslator {

    private data class BingSession(
        val schemeAndHost: String,
        val ig: String,
        val iid: String,
        val key: String,
        val token: String,
        val cookieHeader: String,
        val expiresAtMillis: Long
    )

    private val enToZhCache = ConcurrentHashMap<String, String>()
    private val zhToEnCache = ConcurrentHashMap<String, String>()
    private val requestSemaphore = Semaphore(6)
    private val bingAuthMutex = Mutex()
    private val googleCooldownUntil = AtomicLong(0L)

    @Volatile
    private var cachedBingSession: BingSession? = null

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override fun clearCache() {
        enToZhCache.clear()
        zhToEnCache.clear()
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
        return latinCount >= 4 && cjkCount * 2 < latinCount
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
            val shortItems = ArrayList<String>(pendingUnique.size)
            val longItems = ArrayList<String>()
            for (item in pendingUnique) {
                if (item.length > LONG_PARAGRAPH_THRESHOLD) {
                    longItems.add(item)
                } else {
                    shortItems.add(item)
                }
            }

            supervisorScope {
                val shortJobs = buildBatches(shortItems, maxItems = MAX_BATCH_ITEMS, maxTotalChars = MAX_BATCH_CHARS).map { batch ->
                    async {
                        translateChunkWithFailover(batch)
                    }
                }
                val longJobs = longItems.map { paragraph ->
                    async {
                        val translated = translatePreservingLongParagraph(paragraph)
                        if (!translated.isNullOrBlank() && translated != paragraph) {
                            enToZhCache[paragraph] = translated
                        }
                    }
                }
                (shortJobs + longJobs).awaitAll()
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

        val googleEn = translateViaGoogleBatch(listOf(clean), sourceLang = "zh-CN", targetLang = "en")
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        if (googleEn != null) {
            zhToEnCache[clean] = googleEn
            return@withContext googleEn
        }

        val bingEn = translateViaBingBatch(listOf(clean), fromLang = "zh-Hans", toLang = "en")
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        if (bingEn != null) {
            zhToEnCache[clean] = bingEn
            return@withContext bingEn
        }

        val youdaoEn = requestYoudaoLines(clean, type = "ZH_CN2EN", timeoutMs = 3_500L)
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        if (youdaoEn != null) {
            zhToEnCache[clean] = youdaoEn
        }
        youdaoEn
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

    private suspend fun translateChunkWithFailover(chunk: List<String>) {
        if (chunk.isEmpty()) return

        val keys = currentTranslatorKeys()
        if (keys != null && keys.llmApiKey.isNotBlank()) {
            val llmMapped = translateViaOpenAiCompatibleLlm(chunk, keys)
            if (recordBatchTranslations(chunk, llmMapped, applyTerminologyPolish = false)) return
        }
        if (keys != null && keys.deepLApiKey.isNotBlank()) {
            val deepLMapped = translateViaDeepLBatch(chunk, keys.deepLApiKey)
            if (recordBatchTranslations(chunk, deepLMapped, applyTerminologyPolish = false)) return
        }

        if (clockMillis() >= googleCooldownUntil.get()) {
            val hedgedWinner = raceGoogleWithHedgedBing(chunk)
            if (recordBatchTranslations(chunk, hedgedWinner, applyTerminologyPolish = true)) return
        } else {
            val bingMapped = translateViaBingBatch(chunk, fromLang = "auto-detect", toLang = "zh-Hans")
            if (recordBatchTranslations(chunk, bingMapped, applyTerminologyPolish = true)) return
        }

        // Tier 3a: Youdao batch lines
        val youdaoMapped = translateChunkViaYoudao(chunk)
        if (recordBatchTranslations(chunk, youdaoMapped, applyTerminologyPolish = true)) return

        // Tier 3b: Per-item Youdao -> MyMemory fallback
        supervisorScope {
            chunk.map { item ->
                async {
                    val translated = translateSingleTier3WithFallback(item)
                    if (!translated.isNullOrBlank() && translated != item) {
                        enToZhCache[item] = polishZeroKeyAiTerms(item, translated)
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun raceGoogleWithHedgedBing(chunk: List<String>): List<String>? = supervisorScope {
        val resultChannel = Channel<List<String>>(capacity = 2)
        val bingStartGate = CompletableDeferred<Unit>()
        val allNullSignal = CompletableDeferred<Unit>()
        val failedCount = AtomicInteger(0)

        val googleJob = launch {
            val res = translateViaGoogleBatch(chunk, sourceLang = "en", targetLang = "zh-CN")
            if (res != null && res.size == chunk.size) {
                resultChannel.trySend(res)
            } else {
                bingStartGate.complete(Unit)
                if (failedCount.incrementAndGet() >= 2) {
                    allNullSignal.complete(Unit)
                }
            }
        }

        val bingJob = launch {
            withTimeoutOrNull(HEDGE_DELAY_MS) { bingStartGate.await() }
            val res = translateViaBingBatch(chunk, fromLang = "auto-detect", toLang = "zh-Hans")
            if (res != null && res.size == chunk.size) {
                resultChannel.trySend(res)
            } else if (failedCount.incrementAndGet() >= 2) {
                allNullSignal.complete(Unit)
            }
        }

        val winner = select<List<String>?> {
            resultChannel.onReceive { it }
            allNullSignal.onAwait { null }
        }
        googleJob.cancel()
        bingJob.cancel()
        resultChannel.close()
        winner
    }

    private fun recordBatchTranslations(
        sources: List<String>,
        targets: List<String>?,
        applyTerminologyPolish: Boolean = true
    ): Boolean {
        if (targets == null || targets.size != sources.size) return false
        var anyTranslated = false
        sources.forEachIndexed { idx, source ->
            val rawTarget = targets[idx].trim()
            val finalTarget = if (applyTerminologyPolish) {
                polishZeroKeyAiTerms(source, rawTarget)
            } else {
                rawTarget
            }
            if (finalTarget.isNotBlank() && finalTarget != source) {
                enToZhCache[source] = finalTarget
                anyTranslated = true
            }
        }
        return anyTranslated || targets.all { it.isNotBlank() }
    }

    private suspend fun currentTranslatorKeys(): OptionalApiKeys? {
        val flow = optionalApiKeysFlow ?: return null
        val keys = runCatching { flow.first() }.getOrNull() ?: return null
        return keys.takeIf { it.hasCustomTranslatorKey }
    }

    private suspend fun translateViaOpenAiCompatibleLlm(
        chunk: List<String>,
        keys: OptionalApiKeys
    ): List<String>? = requestSemaphore.withPermit {
        val apiKey = keys.llmApiKey.trim()
        if (apiKey.isEmpty()) return@withPermit null
        val baseUrl = keys.llmApiBaseUrl.trim().ifBlank { "https://api.siliconflow.cn/v1" }.trimEnd('/')
        val modelName = keys.llmModelName.trim().ifBlank { "Qwen/Qwen2.5-7B-Instruct" }
        val endpoint = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"

        val payload = json.encodeToString(
            OpenAiChatRequest(
                model = modelName,
                temperature = 0.2,
                messages = listOf(
                    OpenAiChatMessage(role = "system", content = EDITORIAL_LLM_PROMPT),
                    OpenAiChatMessage(role = "user", content = json.encodeToString(chunk))
                )
            )
        )

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .build()

        val rawResponse = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 10_000L)
            ?: return@withPermit null
        val parsed = runCatching { json.decodeFromString<OpenAiChatResponse>(rawResponse) }.getOrNull()
            ?: return@withPermit null
        val content = parsed.choices.firstOrNull()?.message?.content ?: return@withPermit null
        parseLlmJsonArray(content, expectedSize = chunk.size)
    }

    private fun parseLlmJsonArray(rawContent: String, expectedSize: Int): List<String>? {
        var trimmed = rawContent.trim()
        if (trimmed.startsWith("```")) {
            trimmed = trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .substringBeforeLast("```")
                .trim()
        }
        val startIdx = trimmed.indexOf('[')
        val endIdx = trimmed.lastIndexOf(']')
        if (startIdx >= 0 && endIdx > startIdx) {
            trimmed = trimmed.substring(startIdx, endIdx + 1)
        }
        val decoded = runCatching { json.decodeFromString<List<String>>(trimmed) }.getOrNull() ?: return null
        return if (decoded.size == expectedSize && decoded.all { it.isNotBlank() }) decoded else null
    }

    private suspend fun translateViaDeepLBatch(
        chunk: List<String>,
        rawApiKey: String
    ): List<String>? = requestSemaphore.withPermit {
        val key = rawApiKey.trim()
        if (key.isEmpty()) return@withPermit null
        val endpoint = if (key.endsWith(":fx", ignoreCase = true)) deepLFreeUrl else deepLProUrl
        val payload = json.encodeToString(DeepLTranslateRequest(text = chunk, target_lang = "ZH-HANS"))
        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "DeepL-Auth-Key $key")
            .header("Content-Type", "application/json")
            .build()

        val rawResponse = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = 6_000L)
            ?: return@withPermit null
        val parsed = runCatching { json.decodeFromString<DeepLTranslateResponse>(rawResponse) }.getOrNull()
            ?: return@withPermit null
        val mapped = parsed.translations.map { it.text.trim() }
        if (mapped.size == chunk.size && mapped.all { it.isNotBlank() }) mapped else null
    }

    private fun polishZeroKeyAiTerms(source: String, translated: String): String {
        var out = translated
            .replace("拥抱脸", "Hugging Face")
            .replace("拥抱面孔", "Hugging Face")
            .replace("抱脸", "Hugging Face")
        if (source.contains("Computer Use", ignoreCase = true) || source.contains("computer-use", ignoreCase = true)) {
            out = out.replace("计算机使用", "Computer Use")
        }
        if (source.contains("agent", ignoreCase = true) && !source.contains("agency", ignoreCase = true)) {
            out = out.replace("代理商", "智能体").replace("特工", "智能体")
        }
        if (source.contains("transformer", ignoreCase = true)) {
            out = out.replace("变形金刚", "Transformer")
        }
        return out
    }

    private suspend fun translatePreservingLongParagraph(paragraph: String): String? {
        val segments = splitIntoSegments(paragraph, maxLen = SEGMENT_MAX_CHARS)
        if (segments.isEmpty()) return null
        val results = MutableList<String?>(segments.size) { null }

        var offset = 0
        for (batch in buildBatches(segments, maxItems = 6, maxTotalChars = MAX_BATCH_CHARS)) {
            val mapped = translateViaGoogleBatch(batch, sourceLang = "en", targetLang = "zh-CN")
                ?: translateViaBingBatch(batch, fromLang = "auto-detect", toLang = "zh-Hans")
                ?: translateChunkViaYoudao(batch)

            batch.forEachIndexed { idx, seg ->
                val translated = mapped?.getOrNull(idx)?.takeIf { it.isNotBlank() }
                    ?: translateSingleTier3WithFallback(seg)
                    ?: seg
                results[offset + idx] = translated
            }
            offset += batch.size
        }

        val combined = buildString {
            results.forEachIndexed { idx, seg ->
                val cleanSeg = seg.orEmpty().trim()
                if (cleanSeg.isEmpty()) return@forEachIndexed
                if (idx > 0 && isNotEmpty()) {
                    val prevChar = this[length - 1]
                    if (prevChar !in CHINESE_PUNCTUATION) {
                        append(' ')
                    }
                }
                append(cleanSeg)
            }
        }.trim()

        return combined.takeIf { it.isNotBlank() }
    }

    private suspend fun translateViaGoogleBatch(
        items: List<String>,
        sourceLang: String,
        targetLang: String
    ): List<String>? {
        if (items.isEmpty()) return emptyList()
        if (clockMillis() < googleCooldownUntil.get()) return null

        val primary = requestGoogleBatchEndpoint(
            url = "$googleGtxUrl?client=gtx&sl=$sourceLang&tl=$targetLang",
            items = items,
            timeoutMs = 1_800L
        )
        if (primary != null) return primary

        val mirror = requestGoogleBatchEndpoint(
            url = "$googleMirrorUrl?client=dict-chrome-ex&sl=$sourceLang&tl=$targetLang",
            items = items,
            timeoutMs = 1_500L
        )
        if (mirror != null) return mirror

        googleCooldownUntil.set(clockMillis() + GOOGLE_COOLDOWN_MS)
        return null
    }

    private suspend fun requestGoogleBatchEndpoint(
        url: String,
        items: List<String>,
        timeoutMs: Long
    ): List<String>? = requestSemaphore.withPermit {
        val formBuilder = FormBody.Builder()
        items.forEach { formBuilder.add("q", it) }

        val request = Request.Builder()
            .url(url)
            .post(formBuilder.build())
            .header("User-Agent", EDGE_UA)
            .header("Accept", "application/json, text/plain, */*")
            .build()

        val rawJson = okHttpClient.fetchUtf8WithTimeout(request, timeoutMs = timeoutMs) ?: return@withPermit null
        parseGoogleBatchJson(rawJson, expectedSize = items.size)
    }

    private fun parseGoogleBatchJson(rawJson: String, expectedSize: Int): List<String>? {
        val element = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
        return when (element) {
            is JsonArray -> {
                if (element.size != expectedSize) return null
                val mapped = element.mapNotNull(::extractGoogleArrayEntry)
                if (mapped.size == expectedSize && mapped.all { it.isNotBlank() }) mapped else null
            }

            is JsonObject -> {
                if (expectedSize != 1) return null
                val arr = element["value"] as? JsonArray ?: return null
                val first = arr.firstOrNull()?.jsonPrimitive?.content?.trim().orEmpty()
                if (first.isNotBlank()) listOf(first) else null
            }

            else -> null
        }
    }

    private fun extractGoogleArrayEntry(item: JsonElement): String? {
        return when (item) {
            is JsonPrimitive -> item.content.trim().takeIf { it.isNotBlank() }
            is JsonArray -> item.firstOrNull()?.let { first ->
                (first as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() }
            }

            else -> null
        }
    }

    private suspend fun translateViaBingBatch(
        items: List<String>,
        fromLang: String,
        toLang: String
    ): List<String>? {
        if (items.isEmpty()) return emptyList()
        val firstSession = getOrFetchBingSession(forceRefresh = false) ?: return null
        val firstResult = requestBingWithSession(firstSession, items, fromLang, toLang)
        if (firstResult != null) return firstResult

        // Token or cookie might have expired; refresh once cleanly and retry
        cachedBingSession = null
        val refreshed = getOrFetchBingSession(forceRefresh = true) ?: return null
        return requestBingWithSession(refreshed, items, fromLang, toLang)
    }

    private suspend fun getOrFetchBingSession(forceRefresh: Boolean): BingSession? = bingAuthMutex.withLock {
        val now = clockMillis()
        val existing = cachedBingSession
        if (!forceRefresh && existing != null && now < existing.expiresAtMillis) {
            return@withLock existing
        }

        val fetched = withContext(Dispatchers.IO) {
            withTimeoutOrNull(4_500L) {
                runCatching {
                    val request = Request.Builder()
                        .url(bingTranslatorPageUrl)
                        .header("User-Agent", EDGE_UA)
                        .header("Accept", "text/html,application/xhtml+xml")
                        .build()

                    okHttpClient.newCall(request).await().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val html = resp.body?.bytes()?.let { String(it, Charsets.UTF_8) } ?: return@use null
                        val ig = bingIgRegex.find(html)?.groupValues?.get(1)?.trim().orEmpty()
                        val iid = bingIidRegex.find(html)?.groupValues?.get(1)?.trim()?.ifBlank { null }
                            ?: "translator.5024"
                        val abuseMatch = bingAbuseRegex.find(html) ?: return@use null
                        val key = abuseMatch.groupValues[1]
                        val token = abuseMatch.groupValues[2]
                        if (ig.isBlank() || token.isBlank()) return@use null

                        val finalUrl = resp.request.url
                        val isDefaultPort = (finalUrl.scheme == "https" && finalUrl.port == 443) ||
                            (finalUrl.scheme == "http" && finalUrl.port == 80)
                        val schemeAndHost = buildString {
                            append(finalUrl.scheme)
                            append("://")
                            append(finalUrl.host)
                            if (!isDefaultPort) {
                                append(':')
                                append(finalUrl.port)
                            }
                        }

                        val cookiePairs = generateSequence(resp) { it.priorResponse }
                            .flatMap { r -> r.headers("Set-Cookie").asSequence() }
                            .map { header -> header.substringBefore(';').trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .joinToString("; ")

                        BingSession(
                            schemeAndHost = schemeAndHost,
                            ig = ig,
                            iid = iid,
                            key = key,
                            token = token,
                            cookieHeader = cookiePairs,
                            expiresAtMillis = clockMillis() + BING_SESSION_TTL_MS
                        )
                    }
                }.getOrNull()
            }
        }

        if (fetched != null) {
            cachedBingSession = fetched
        }
        fetched
    }

    private suspend fun requestBingWithSession(
        session: BingSession,
        items: List<String>,
        fromLang: String,
        toLang: String
    ): List<String>? = requestSemaphore.withPermit {
        val sanitized = items.map { it.replace(BING_BATCH_SEPARATOR, " ") }
        val joinedText = sanitized.joinToString("\n$BING_BATCH_SEPARATOR\n")

        val body = FormBody.Builder()
            .add("fromLang", fromLang)
            .add("to", toLang)
            .add("text", joinedText)
            .add("token", session.token)
            .add("key", session.key)
            .build()

        val endpoint = "${session.schemeAndHost}/ttranslatev3?isVertical=1&IG=${session.ig}&IID=${session.iid}.1"
        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(body)
            .header("User-Agent", EDGE_UA)
            .header("Referer", "${session.schemeAndHost}/translator")
            .header("Origin", session.schemeAndHost)
        if (session.cookieHeader.isNotBlank()) {
            requestBuilder.header("Cookie", session.cookieHeader)
        }

        val rawJson = okHttpClient.fetchUtf8WithTimeout(requestBuilder.build(), timeoutMs = 4_500L)
            ?: return@withPermit null
        val parsed = runCatching { json.decodeFromString<List<BingTranslateResponseItem>>(rawJson) }
            .getOrNull()
            ?: return@withPermit null

        val fullText = parsed.firstOrNull()?.translations?.firstOrNull()?.text ?: return@withPermit null
        if (fullText.isBlank()) return@withPermit null

        if (items.size == 1) {
            return@withPermit listOf(fullText.trim())
        }

        val parts = fullText.split(bingSplitRegex).map { it.trim() }
        if (parts.size == items.size && parts.all { it.isNotBlank() }) parts else null
    }

    private suspend fun translateChunkViaYoudao(chunk: List<String>): List<String>? {
        val joined = chunk.joinToString("\n")
        val lines = requestYoudaoLines(joined, type = "EN2ZH_CN", timeoutMs = 5_000L) ?: return null
        return if (lines.size == chunk.size) lines else null
    }

    private suspend fun translateSingleTier3WithFallback(text: String): String? {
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

    private fun buildBatches(
        items: List<String>,
        maxItems: Int,
        maxTotalChars: Int
    ): List<List<String>> {
        if (items.isEmpty()) return emptyList()
        val batches = ArrayList<List<String>>()
        var current = ArrayList<String>(maxItems)
        var currentChars = 0

        for (item in items) {
            if (current.isNotEmpty() && (current.size >= maxItems || currentChars + item.length > maxTotalChars)) {
                batches.add(current)
                current = ArrayList(maxItems)
                currentChars = 0
            }
            current.add(item)
            currentChars += item.length
        }
        if (current.isNotEmpty()) {
            batches.add(current)
        }
        return batches
    }

    private fun splitIntoSegments(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val sentences = text.split(sentenceSplitRegex)
        val result = ArrayList<String>()
        val buffer = StringBuilder()

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                result.add(buffer.toString().trim())
                buffer.clear()
            }
        }

        for (sentence in sentences) {
            val s = sentence.trim()
            if (s.isEmpty()) continue
            if (s.length > maxLen) {
                flushBuffer()
                splitByWords(s, maxLen, result)
                continue
            }
            if (buffer.isNotEmpty() && buffer.length + 1 + s.length > maxLen) {
                flushBuffer()
            }
            if (buffer.isNotEmpty()) buffer.append(' ')
            buffer.append(s)
        }
        flushBuffer()
        return result
    }

    private fun splitByWords(text: String, maxLen: Int, out: MutableList<String>) {
        var start = 0
        while (start < text.length) {
            val endLimit = (start + maxLen).coerceAtMost(text.length)
            if (endLimit == text.length) {
                out.add(text.substring(start).trim())
                break
            }
            val spaceIdx = text.lastIndexOf(' ', endLimit)
            val cut = if (spaceIdx > start + maxLen / 2) spaceIdx else endLimit
            out.add(text.substring(start, cut).trim())
            start = if (cut < text.length && text[cut] == ' ') cut + 1 else cut
        }
    }

    private fun normalizeSingleLine(text: String): String {
        return text.replace(Regex("""[\r\n]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private companion object {
        const val MAX_BATCH_ITEMS = 12
        const val MAX_BATCH_CHARS = 2400
        const val LONG_PARAGRAPH_THRESHOLD = 1800
        const val SEGMENT_MAX_CHARS = 1600
        const val GOOGLE_COOLDOWN_MS = 300_000L
        const val HEDGE_DELAY_MS = 700L
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val EDITORIAL_LLM_PROMPT =
            "你是一名资深国际科技与财经媒体中文主编。请将用户输入的 JSON 英文字符串数组逐条编译为自然、地道、信达雅、无机翻腔的简体中文资讯文本。" +
                "严格保留 OpenAI、Claude、DeepMind、Hugging Face、GitHub、Llama、Transformer、MCP、Rust 等专有名词；" +
                "Agent 译为智能体，Fine-tuning 译为微调，Open-source 译为开源。" +
                "必须严格输出与输入数组长度完全一致的纯 JSON 字符串数组（例如 [\"译文1\", \"译文2\"]），不要输出 Markdown 代码块或任何额外解释。"
        const val BING_SESSION_TTL_MS = 480_000L
        const val BING_BATCH_SEPARATOR = "===991==="

        const val EDGE_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        val CHINESE_PUNCTUATION = setOf('。', '！', '？', '…', '，', '；', '：', '、')
        val cjkRegex = Regex("""[\u4E00-\u9FFF]""")
        val sentenceSplitRegex = Regex("""(?<=[.!?])\s+""")
        val bingIgRegex = Regex("""IG:"([^"]+)"""")
        val bingIidRegex = Regex("""data-iid="([^"]+)"""")
        val bingAbuseRegex = Regex("""params_AbusePreventionHelper\s*=\s*\[(\d+),"([^"]+)",(\d+)\]""")
        val bingSplitRegex = Regex("""\s*===991===\s*""")
    }
}
