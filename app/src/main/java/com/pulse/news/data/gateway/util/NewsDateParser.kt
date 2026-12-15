package com.pulse.news.data.gateway.util

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/**
 * Resilient multi-format news timestamp parser & strict 30-day window validator.
 */
object NewsDateParser {

    const val THIRTY_DAYS_MILLIS: Long = 30L * 24L * 60L * 60L * 1000L
    private const val CLOCK_SKEW_TOLERANCE_MILLIS: Long = 10L * 60L * 1000L

    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private val localDateTimeFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US)
    )

    private val rfc1123Fallback: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("EEE, dd MMM yyyy HH:mm:ss Z")
        .toFormatter(Locale.ENGLISH)

    private val rfc1123NoComma: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("dd MMM yyyy HH:mm:ss Z")
        .toFormatter(Locale.ENGLISH)

    fun parseToMillis(rawDate: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
        val text = rawDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        // 1. ISO-8601 Instant / OffsetDateTime
        runCatching { return Instant.parse(text).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(text).toInstant().toEpochMilli() }

        // 2. RFC-1123 (RSS pubDate: "Thu, 10 Dec 2026 02:13:28 GMT" / "+0800")
        runCatching { return ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(text, rfc1123Fallback).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(text, rfc1123NoComma).toInstant().toEpochMilli() }

        // 3. GDELT compact UTC format: 20261210T021500Z
        if (text.length == 16 && text.endsWith("Z") && text[8] == 'T') {
            runCatching {
                val ldt = LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US))
                return ldt.atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
            }
        }

        // 4. Local Chinese formats: "2026-12-10 10:14:51"
        for (formatter in localDateTimeFormatters) {
            runCatching {
                val ldt = LocalDateTime.parse(text, formatter)
                return ldt.atZone(shanghaiZone).toInstant().toEpochMilli()
            }
        }

        // 5. Relative expressions returned by some feeds ("2小时前", "3天前")
        parseRelativeChineseTime(text, nowMillis)?.let { return it }

        return null
    }

    /**
     * Enforces [nowMillis - 30 days, nowMillis]. Clamps minor positive clock skew (<= 10 min) to [nowMillis].
     */
    fun clampWithinLast30DaysOrNull(publishedAtMillis: Long, nowMillis: Long): Long? {
        if (publishedAtMillis <= 0L) return null
        val lowerBound = nowMillis - THIRTY_DAYS_MILLIS
        val upperBound = nowMillis + CLOCK_SKEW_TOLERANCE_MILLIS
        if (publishedAtMillis < lowerBound || publishedAtMillis > upperBound) {
            return null
        }
        return minOf(publishedAtMillis, nowMillis)
    }

    private fun parseRelativeChineseTime(text: String, nowMillis: Long): Long? {
        if (text.contains("刚刚")) return nowMillis
        val match = Regex("""(\d+)\s*(分钟|小时|天)前""").find(text) ?: return null
        val amount = match.groupValues[1].toLongOrNull() ?: return null
        val offset = when (match.groupValues[2]) {
            "分钟" -> amount * 60_000L
            "小时" -> amount * 3_600_000L
            "天" -> amount * 86_400_000L
            else -> return null
        }
        return nowMillis - offset
    }
}
