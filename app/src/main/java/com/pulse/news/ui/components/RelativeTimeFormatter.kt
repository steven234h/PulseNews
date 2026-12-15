package com.pulse.news.ui.components

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RelativeTimeFormatter {

    fun format(publishedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (publishedAtMillis <= 0L) return "刚刚"
        val diff = (nowMillis - publishedAtMillis).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = diff / 3_600_000L
        val days = diff / 86_400_000L

        return when {
            minutes < 1 -> "刚刚"
            minutes < 60 -> "${minutes}分钟前"
            hours < 24 -> "${hours}小时前"
            days < 30 -> "${days}天前"
            else -> SimpleDateFormat("MM-dd", Locale.CHINA).format(Date(publishedAtMillis))
        }
    }
}
