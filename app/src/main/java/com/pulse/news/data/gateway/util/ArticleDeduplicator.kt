package com.pulse.news.data.gateway.util

import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.NewsMedia
import java.security.MessageDigest

/**
 * Canonicalizes article URLs/titles, generates stable IDs, and deduplicates overlapping news
 * across multiple public sources while preserving the richest media variant.
 */
object ArticleDeduplicator {

    private val trackingParams = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "spm", "from", "oc", "ref", "aid", "tid", "c"
    )

    fun canonicalizeUrl(url: String): String {
        val trimmed = url.trim()
        val hashIndex = trimmed.indexOf('#')
        val withoutFragment = if (hashIndex >= 0) trimmed.substring(0, hashIndex) else trimmed
        val qIndex = withoutFragment.indexOf('?')
        if (qIndex < 0) return withoutFragment.trimEnd('/')

        val base = withoutFragment.substring(0, qIndex).trimEnd('/')
        val query = withoutFragment.substring(qIndex + 1)
        val keptParams = query.split('&')
            .filter { it.isNotBlank() }
            .filter { param ->
                val key = param.substringBefore('=').lowercase()
                key !in trackingParams
            }
            .sorted()

        return if (keptParams.isEmpty()) base else "$base?${keptParams.joinToString("&")}"
    }

    fun normalizeTitle(title: String): String {
        return title.lowercase()
            .replace(Regex("""[【】\[\]()（）《》""''"':：,，.。!！?？\-—|_·\s]+"""), "")
    }

    fun stableId(articleUrl: String, title: String): String {
        val seed = canonicalizeUrl(articleUrl).ifBlank { normalizeTitle(title) }
        val bytes = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    fun deduplicate(articles: List<NewsArticle>): List<NewsArticle> {
        if (articles.isEmpty()) return emptyList()
        val result = ArrayList<NewsArticle>(articles.size)
        val seenUrls = HashMap<String, Int>()
        val normalizedTitles = ArrayList<String>()

        for (candidate in articles) {
            val canonUrl = canonicalizeUrl(candidate.articleUrl)
            val normTitle = normalizeTitle(candidate.title)

            val existingByUrlIndex = seenUrls[canonUrl]
            if (existingByUrlIndex != null) {
                result[existingByUrlIndex] = mergeArticles(result[existingByUrlIndex], candidate)
                continue
            }

            var matchedTitleIndex = -1
            for (i in result.indices) {
                if (diceSimilarity(normalizedTitles[i], normTitle) >= 0.78) {
                    matchedTitleIndex = i
                    break
                }
            }

            if (matchedTitleIndex >= 0) {
                result[matchedTitleIndex] = mergeArticles(result[matchedTitleIndex], candidate)
            } else {
                val index = result.size
                result.add(candidate)
                seenUrls[canonUrl] = index
                normalizedTitles.add(normTitle)
            }
        }
        return result
    }

    fun diceSimilarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0

        val bigramsA = HashSet<String>(a.length)
        for (i in 0 until a.length - 1) bigramsA.add(a.substring(i, i + 2))

        val bigramsB = HashSet<String>(b.length)
        for (i in 0 until b.length - 1) bigramsB.add(b.substring(i, i + 2))

        val intersection = bigramsA.count { it in bigramsB }
        return (2.0 * intersection) / (bigramsA.size + bigramsB.size)
    }

    private fun mergeArticles(existing: NewsArticle, incoming: NewsArticle): NewsArticle {
        val preferredMedia = if (mediaRichness(incoming.media) > mediaRichness(existing.media)) {
            incoming.media
        } else {
            existing.media
        }
        val preferredSummary = if (incoming.summary.length > existing.summary.length) {
            incoming.summary
        } else {
            existing.summary
        }
        val preferredUrl = if (
            existing.articleUrl.contains("news.google.com") &&
            !incoming.articleUrl.contains("news.google.com")
        ) {
            incoming.articleUrl
        } else {
            existing.articleUrl
        }
        val preferredDomain = if (existing.domainTag == NewsDomain.GENERAL && incoming.domainTag != NewsDomain.GENERAL) {
            incoming.domainTag
        } else {
            existing.domainTag
        }

        return existing.copy(
            summary = preferredSummary,
            articleUrl = preferredUrl,
            media = preferredMedia,
            domainTag = preferredDomain,
            publishedAtMillis = maxOf(existing.publishedAtMillis, incoming.publishedAtMillis)
        )
    }

    private fun mediaRichness(media: NewsMedia): Int = when (media) {
        is NewsMedia.Video -> if (media.isDirectStream) 5 else 4
        is NewsMedia.ThreeImages -> 3
        is NewsMedia.SingleImage -> 2
        NewsMedia.TextOnly -> 1
    }
}
