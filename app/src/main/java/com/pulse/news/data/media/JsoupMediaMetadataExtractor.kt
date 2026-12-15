package com.pulse.news.data.media

import com.pulse.news.data.network.await
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.net.URI

/**
 * Concurrent Jsoup + HTTP OpenGraph / Twitter Card / HTML5 media sniffer.
 */
class JsoupMediaMetadataExtractor(
    private val okHttpClient: OkHttpClient
) : MediaMetadataExtractor {

    override suspend fun enrichArticles(
        articles: List<NewsArticle>,
        maxConcurrency: Int
    ): List<NewsArticle> = withContext(Dispatchers.IO) {
        if (articles.isEmpty()) return@withContext articles
        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        supervisorScope {
            articles.map { article ->
                async {
                    if (!shouldFetchHtml(article)) {
                        article
                    } else {
                        val enrichedMedia = semaphore.withPermit {
                            withTimeoutOrNull(PER_ARTICLE_TIMEOUT_MS) {
                                fetchAndExtract(article.articleUrl, article.media)
                            }
                        }
                        if (enrichedMedia != null) {
                            article.copy(media = enrichedMedia)
                        } else {
                            article
                        }
                    }
                }
            }.awaitAll()
        }
    }

    override fun extractFromHtml(
        articleUrl: String,
        html: String,
        existingMedia: NewsMedia
    ): NewsMedia {
        if (html.isBlank()) return existingMedia
        val doc = Jsoup.parse(html, articleUrl)
        val baseUri = runCatching { URI(articleUrl) }.getOrNull()

        // 1. Sniff video sources (OpenGraph, Twitter Player, HTML5 <video>, and direct stream URLs)
        val existingVideo = existingMedia as? NewsMedia.Video
        val rawVideoUrl = existingVideo?.videoUrl ?: findVideoUrl(doc, html, baseUri)
        val isDirectStream = rawVideoUrl?.let { url ->
            NewsMedia.isDirectVideoUrl(url) || existingVideo?.isDirectStream == true
        } ?: false

        // 2. Collect cover & body images
        val candidateImages = LinkedHashSet<String>()
        existingMedia.allImageUrls().forEach { addIfValidImage(candidateImages, it, baseUri) }

        val metaImageSelectors = listOf(
            "meta[property=og:image:secure_url]",
            "meta[property=og:image]",
            "meta[name=og:image]",
            "meta[property=twitter:image]",
            "meta[name=twitter:image]",
            "meta[name=twitter:image:src]",
            "link[rel=image_src]"
        )
        for (selector in metaImageSelectors) {
            val el = doc.selectFirst(selector) ?: continue
            val attr = if (selector.startsWith("link")) el.attr("href") else el.attr("content")
            addIfValidImage(candidateImages, attr, baseUri)
        }

        val bodySelectors = listOf(
            "article img",
            ".left_zw img",
            "#paragraph img",
            ".article-content img",
            ".post-content img",
            ".content img",
            "main img",
            "img"
        )
        for (selector in bodySelectors) {
            val imgs = doc.select(selector)
            for (img in imgs) {
                if (candidateImages.size >= 5) break
                val rawSrc = listOf(
                    img.attr("data-original"),
                    img.attr("data-src"),
                    img.attr("data-lazy-src"),
                    img.attr("src")
                ).firstOrNull { it.isNotBlank() } ?: continue
                addIfValidImage(candidateImages, rawSrc, baseUri)
            }
            if (candidateImages.size >= 3) break
        }

        val resolvedImages = candidateImages.toList()
        if (rawVideoUrl != null) {
            return NewsMedia.Video(
                videoUrl = upgradeKnownCdnHttps(rawVideoUrl),
                coverImageUrl = resolvedImages.firstOrNull() ?: existingVideo?.coverImageUrl,
                isDirectStream = isDirectStream,
                durationLabel = existingVideo?.durationLabel
            )
        }

        return NewsMedia.fromUrls(imageUrls = resolvedImages)
    }

    private fun shouldFetchHtml(article: NewsArticle): Boolean {
        val url = article.articleUrl
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        // Google News encrypted wrapper URLs require interactive JS redirect; skip HTML fetch to save latency
        if (url.contains("news.google.com/rss/articles/", ignoreCase = true)) return false
        // Skip items that already carry cover/video metadata from RSS/JSON feeds
        return article.media == NewsMedia.TextOnly
    }

    private suspend fun fetchAndExtract(articleUrl: String, existingMedia: NewsMedia): NewsMedia? {
        val request = Request.Builder()
            .url(articleUrl)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9,zh-CN;q=0.8")
            .build()

        return runCatching {
            okHttpClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) return@use null
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.isNotBlank() &&
                    !contentType.contains("html", ignoreCase = true) &&
                    !contentType.contains("xhtml", ignoreCase = true) &&
                    !contentType.contains("text/plain", ignoreCase = true)
                ) {
                    return@use null
                }
                val body = response.body ?: return@use null
                val htmlBytes = readBoundedBytes(body.byteStream(), MAX_HTML_BYTES)
                val html = htmlBytes.toString(Charsets.UTF_8)
                val finalUrl = response.request.url.toString()
                extractFromHtml(finalUrl, html, existingMedia)
            }
        }.getOrNull()
    }

    private fun findVideoUrl(doc: org.jsoup.nodes.Document, html: String, baseUri: URI?): String? {
        // Prefer direct stream regex in HTML (e.g. Chinanews vInfo / JSON video fields / <video> sources)
        directVideoStreamRegex.find(html)?.value?.let { direct ->
            return normalizeUrl(direct, baseUri)
        }

        val videoMetaSelectors = listOf(
            "meta[property=og:video:secure_url]" to "content",
            "meta[property=og:video:url]" to "content",
            "meta[property=og:video]" to "content",
            "meta[name=twitter:player:stream]" to "content",
            "video source[src]" to "src",
            "video[src]" to "src",
            "meta[name=twitter:player]" to "content"
        )
        for ((selector, attr) in videoMetaSelectors) {
            val value = doc.selectFirst(selector)?.attr(attr)?.trim().orEmpty()
            val normalized = normalizeUrl(value, baseUri)
            if (normalized != null) {
                return normalized
            }
        }
        return null
    }

    private fun addIfValidImage(target: MutableSet<String>, rawUrl: String, baseUri: URI?) {
        val normalized = normalizeUrl(rawUrl, baseUri) ?: return
        val lower = normalized.lowercase()
        if (EXCLUDED_IMAGE_PATTERNS.any { lower.contains(it) }) return
        if (lower.endsWith(".svg") || lower.endsWith(".ico")) return
        target.add(upgradeKnownCdnHttps(normalized))
    }

    private fun normalizeUrl(raw: String, baseUri: URI?): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true) || trimmed.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val candidate = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            baseUri != null -> runCatching { baseUri.resolve(trimmed).toString() }.getOrNull()
            else -> null
        } ?: return null

        return candidate.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun upgradeKnownCdnHttps(url: String): String {
        return when {
            url.startsWith("http://poss-videocloud.cns.com.cn") -> url.replaceFirst("http://", "https://")
            url.startsWith("http://www.bing.com/th") -> url.replaceFirst("http://", "https://")
            else -> url
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_HTML_BYTES = 262_144 // 256 KB
        const val PER_ARTICLE_TIMEOUT_MS = 2_800L
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        val directVideoStreamRegex = Regex(
            """https?://[A-Za-z0-9._~:/?#\[\]@!$&()*+,;=%-]+\.(?:mp4|m3u8)(?:\?[A-Za-z0-9._~:/?#\[\]@!$&()*+,;=%-]*)?""",
            RegexOption.IGNORE_CASE
        )

        val EXCLUDED_IMAGE_PATTERNS = listOf(
            "logo",
            "favicon",
            "rsslogo",
            "/icon",
            "icon_",
            "_icon",
            "avatar",
            "spacer.gif",
            "1x1",
            "pixel",
            "fileftp/",
            "qrcode",
            "badge",
            "wx_share"
        )
    }
}
