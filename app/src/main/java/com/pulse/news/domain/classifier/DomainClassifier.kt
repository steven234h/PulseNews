package com.pulse.news.domain.classifier

import com.pulse.news.domain.model.NewsDomain

/**
 * Deep module interface for deterministic, non-null domain classification of news articles.
 */
interface DomainClassifier {
    fun classify(
        title: String,
        summary: String = "",
        rawCategories: List<String> = emptyList(),
        sourceHint: String = "",
        articleUrl: String = ""
    ): NewsDomain
}
