package com.pulse.news.data.gateway.adapter

import com.pulse.news.data.gateway.util.NewsDateParser
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * Shared RSS 2.0 / Atom XML parser helper for international public news feeds.
 */
internal object RssFeedXmlParser {

    data class ParsedRssEntry(
        val title: String,
        val link: String,
        val descriptionHtml: String,
        val pubDateRaw: String,
        val source: String,
        val categories: List<String>,
        val mediaUrls: List<String>,
        val bingImage: String?,
        val enclosureUrl: String?,
        val enclosureType: String?
    )

    fun parseRssItems(xmlText: String): List<ParsedRssEntry> {
        val trimmed = xmlText.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (!trimmed.startsWith("<") || (!trimmed.contains("<rss", ignoreCase = true) && !trimmed.contains("<feed", ignoreCase = true))) {
            return emptyList()
        }

        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(trimmed))

        val items = ArrayList<ParsedRssEntry>()
        var inItem = false
        var inAuthor = false
        var title = ""
        var link = ""
        var description = ""
        var pubDate = ""
        var source = ""
        val categories = ArrayList<String>()
        val mediaUrls = ArrayList<String>()
        var bingImage: String? = null
        var enclosureUrl: String? = null
        var enclosureType: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.orEmpty()
                    if (tag.equals("item", ignoreCase = true) || tag.equals("entry", ignoreCase = true)) {
                        inItem = true
                        inAuthor = false
                        title = ""
                        link = ""
                        description = ""
                        pubDate = ""
                        source = ""
                        categories.clear()
                        mediaUrls.clear()
                        bingImage = null
                        enclosureUrl = null
                        enclosureType = null
                    } else if (inItem) {
                        when {
                            tag.equals("title", ignoreCase = true) -> title = safeNextText(parser)
                            tag.equals("link", ignoreCase = true) -> {
                                val rel = parser.getAttributeValue(null, "rel")
                                val href = parser.getAttributeValue(null, "href")
                                val text = safeNextText(parser)
                                val candidate = text.ifBlank { href.orEmpty() }
                                if (candidate.isNotBlank() && (rel.isNullOrBlank() || rel.equals("alternate", ignoreCase = true))) {
                                    link = candidate
                                }
                            }
                            tag.equals("description", ignoreCase = true) ||
                                tag.equals("summary", ignoreCase = true) ||
                                tag.equals("content:encoded", ignoreCase = true) ||
                                tag.equals("content", ignoreCase = true) -> {
                                val text = safeNextText(parser)
                                if (text.length > description.length) description = text
                            }
                            tag.equals("pubDate", ignoreCase = true) ||
                                tag.equals("published", ignoreCase = true) ||
                                tag.equals("updated", ignoreCase = true) ||
                                tag.equals("dc:date", ignoreCase = true) -> {
                                val text = safeNextText(parser)
                                if (pubDate.isBlank()) pubDate = text
                            }
                            tag.equals("author", ignoreCase = true) -> {
                                inAuthor = true
                            }
                            tag.equals("name", ignoreCase = true) && inAuthor -> {
                                val text = safeNextText(parser)
                                if (text.isNotBlank() && source.isBlank()) source = text
                            }
                            tag.equals("source", ignoreCase = true) ||
                                tag.equals("News:Source", ignoreCase = true) ||
                                tag.equals("dc:creator", ignoreCase = true) -> {
                                val text = safeNextText(parser)
                                if (text.isNotBlank() && source.isBlank()) source = text
                            }
                            tag.equals("category", ignoreCase = true) -> {
                                val term = parser.getAttributeValue(null, "term")
                                val text = safeNextText(parser).ifBlank { term.orEmpty() }
                                if (text.isNotBlank()) categories.add(text)
                            }
                            tag.equals("News:Image", ignoreCase = true) -> {
                                bingImage = safeNextText(parser).takeIf { it.isNotBlank() }
                            }
                            tag.equals("media:content", ignoreCase = true) ||
                                tag.equals("media:thumbnail", ignoreCase = true) -> {
                                val url = parser.getAttributeValue(null, "url")
                                val medium = parser.getAttributeValue(null, "medium")
                                val type = parser.getAttributeValue(null, "type")
                                if (!url.isNullOrBlank()) {
                                    val isVideo = medium.equals("video", ignoreCase = true) ||
                                        type?.startsWith("video/", ignoreCase = true) == true
                                    if (isVideo) {
                                        if (enclosureUrl.isNullOrBlank()) {
                                            enclosureUrl = url
                                            enclosureType = type ?: "video/mp4"
                                        }
                                    } else if (isLikelyImageResource(url, type, medium)) {
                                        mediaUrls.add(upgradeImageQuality(url))
                                    }
                                }
                            }
                            tag.equals("enclosure", ignoreCase = true) -> {
                                val url = parser.getAttributeValue(null, "url")
                                val type = parser.getAttributeValue(null, "type")
                                if (!url.isNullOrBlank() &&
                                    type?.startsWith("image/", ignoreCase = true) == true &&
                                    isLikelyImageResource(url, type, null)
                                ) {
                                    mediaUrls.add(upgradeImageQuality(url))
                                } else {
                                    enclosureUrl = url
                                    enclosureType = type
                                }
                            }
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inItem && inAuthor && source.isBlank()) {
                        val authorText = parser.text?.trim().orEmpty()
                        if (authorText.isNotBlank()) {
                            source = authorText
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.orEmpty()
                    if (inItem && tag.equals("author", ignoreCase = true)) {
                        inAuthor = false
                    } else if (inItem && (tag.equals("item", ignoreCase = true) || tag.equals("entry", ignoreCase = true))) {
                        if (title.isNotBlank() && link.isNotBlank()) {
                            items.add(
                                ParsedRssEntry(
                                    title = cleanText(title),
                                    link = link.trim(),
                                    descriptionHtml = description,
                                    pubDateRaw = pubDate.trim(),
                                    source = cleanText(source),
                                    categories = categories.toList(),
                                    mediaUrls = mediaUrls.toList(),
                                    bingImage = bingImage?.trim(),
                                    enclosureUrl = enclosureUrl?.trim(),
                                    enclosureType = enclosureType?.trim()
                                )
                            )
                        }
                        inItem = false
                        inAuthor = false
                    }
                }
            }
            eventType = parser.next()
        }
        return items
    }

    fun isLikelyImageResource(
        rawUrl: String,
        mimeType: String? = null,
        medium: String? = null
    ): Boolean {
        if (medium.equals("video", ignoreCase = true) || medium.equals("audio", ignoreCase = true)) {
            return false
        }
        if (mimeType?.startsWith("video/", ignoreCase = true) == true ||
            mimeType?.startsWith("audio/", ignoreCase = true) == true
        ) {
            return false
        }
        val clean = rawUrl.trim().replace("&amp;", "&")
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return false
        }
        val pathLower = clean.substringBefore('?').substringBefore('#').lowercase()
        val nonImageExtensions = listOf(".mp4", ".m3u8", ".webm", ".mov", ".mp3", ".wav", ".ogg", ".svg", ".ico", ".pdf", ".xml")
        return nonImageExtensions.none { pathLower.endsWith(it) }
    }

    fun upgradeImageQuality(rawUrl: String): String {
        var url = rawUrl.trim().replace("&amp;", "&")
        if (url.contains("ichef.bbci.co.uk", ignoreCase = true)) {
            url = url.replace("/standard/240/", "/standard/800/")
                .replace("/ws/240/", "/ws/800/")
                .replace("/news/240/", "/news/800/")
        }
        if (url.contains("/wp-content/uploads/", ignoreCase = true) &&
            !url.contains("w=", ignoreCase = true) &&
            !url.contains("width=", ignoreCase = true)
        ) {
            url = if (url.contains('?')) "$url&w=720" else "$url?w=720"
        }
        return url
    }

    fun extractImagesFromHtmlFragment(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parseBodyFragment(html)
        val urls = LinkedHashSet<String>()
        for (img in doc.select("img")) {
            val src = img.attr("data-original")
                .ifBlank { img.attr("data-src") }
                .ifBlank { img.attr("src") }
                .trim()
            val normalized = when {
                src.startsWith("http://") || src.startsWith("https://") -> src
                src.startsWith("//") -> "https:$src"
                else -> ""
            }
            val lower = normalized.lowercase()
            if (normalized.isNotBlank() &&
                !lower.contains("logo") &&
                !lower.contains("icon") &&
                !lower.contains("1x1") &&
                !lower.endsWith(".svg")
            ) {
                urls.add(upgradeImageQuality(normalized))
            }
        }
        return urls.toList()
    }

    fun extractPlainSummary(html: String, maxChars: Int = 180): String {
        if (html.isBlank()) return ""
        val plain = Jsoup.parseBodyFragment(html).text()
            .replace('\u00A0', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (plain.length <= maxChars) plain else plain.take(maxChars).trimEnd() + "…"
    }

    fun parseValidTimestamp(rawDate: String, fallbackMillis: Long = System.currentTimeMillis()): Long? {
        return NewsDateParser.parseToMillis(rawDate, fallbackMillis)
    }

    private fun cleanText(input: String): String {
        return Jsoup.parseBodyFragment(input).text().replace(Regex("""\s+"""), " ").trim()
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return runCatching { parser.nextText().orEmpty() }.getOrDefault("")
    }
}
