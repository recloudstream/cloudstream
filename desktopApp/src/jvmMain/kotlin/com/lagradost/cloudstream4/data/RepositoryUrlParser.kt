package com.lagradost.cloudstream4.data

import com.lagradost.cloudstream3.app

/**
 * Parses CloudStream extension repository URLs and shortcodes, matching Android's RepositoryManager.
 */
object RepositoryUrlParser {
    private val HTTP_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val REPO_SCHEME_REGEX = Regex("^(cloudstreamrepo://|https://cs\\.repo/\\??)", RegexOption.IGNORE_CASE)
    private val SHORTCODE_REGEX = Regex("^[a-zA-Z0-9!_-]+$")
    private val GH_RAW_REGEX = Regex("^https://raw\\.githubusercontent\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+)/(.*)$")

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return when {
            REPO_SCHEME_REGEX.containsMatchIn(trimmed) -> {
                val stripped = trimmed.replace(REPO_SCHEME_REGEX, "")
                if (stripped.isBlank()) null
                else if (HTTP_REGEX.containsMatchIn(stripped)) stripped
                else "https://$stripped"
            }
            HTTP_REGEX.containsMatchIn(trimmed) -> trimmed
            else -> null
        }
    }

    fun isShortcode(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && SHORTCODE_REGEX.matches(trimmed)
    }

    fun convertRawGitUrl(url: String, useJsDelivrProxy: Boolean): String {
        if (!useJsDelivrProxy) return url
        val match = GH_RAW_REGEX.find(url) ?: return url
        val (user, repo, rest) = match.destructured
        return "https://cdn.jsdelivr.net/gh/$user/$repo@$rest"
    }

    suspend fun resolveRepoUrl(raw: String): String? {
        normalizeUrl(raw)?.let { return it }
        val trimmed = raw.trim()
        if (!isShortcode(trimmed)) return null

        return runCatching {
            if (trimmed.startsWith("!")) {
                val code = trimmed.removePrefix("!")
                val response = app.get("https://py.md/$code", allowRedirects = false)
                val location = response.headers["Location"] ?: return@runCatching null
                if (location.startsWith("https://py.md/404") || location.removeSuffix("/") == "https://py.md") {
                    null
                } else location
            } else {
                val response = app.get("https://cutt.ly/$trimmed", allowRedirects = false)
                val location = response.headers["Location"] ?: return@runCatching null
                if (location.startsWith("https://cutt.ly/404") || location.removeSuffix("/") == "https://cutt.ly") {
                    null
                } else location
            }
        }.getOrNull()
    }
}
