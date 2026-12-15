package com.pulse.news.domain.model

/**
 * Optional third-party API credentials entered by the user in Settings.
 * Default zero-key public adapters remain 100% functional when all fields are blank.
 */
data class OptionalApiKeys(
    val newsApiKey: String = "",
    val gNewsToken: String = "",
    val tavilyApiKey: String = ""
) {
    val hasAnyKey: Boolean
        get() = newsApiKey.isNotBlank() || gNewsToken.isNotBlank() || tavilyApiKey.isNotBlank()
}
