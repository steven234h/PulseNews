package com.pulse.news.domain.model

/**
 * Guaranteed non-null news domain categories with Recommendation-styled badge palette tokens.
 */
enum class NewsDomain(
    val label: String,
    val accentHex: Long,
    val containerHex: Long
) {
    TECH_AI("科技·AI", 0xFF2563EB, 0xFFDBEAFE),
    FINANCE("财经", 0xFFD97706, 0xFFFEF3C7),
    WORLD("国际", 0xFF7C3AED, 0xFFEDE9FE),
    SOCIETY("社会", 0xFFE11D48, 0xFFFFE4E6),
    ENTERTAINMENT("娱乐", 0xFFDB2777, 0xFFFCE7F3),
    SPORTS("体育", 0xFF059669, 0xFFD1FAE5),
    AUTO("汽车", 0xFF0284C7, 0xFFE0F2FE),
    HEALTH("健康", 0xFF16A34A, 0xFFDCFCE7),
    MILITARY("军事", 0xFF475569, 0xFFE2E8F0),
    GENERAL("综合", 0xFFF85959, 0xFFFFE5E5);

    companion object {
        fun fromLabelOrName(raw: String?): NewsDomain {
            if (raw.isNullOrBlank()) return GENERAL
            return entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) || it.label == raw.trim()
            } ?: GENERAL
        }
    }
}
