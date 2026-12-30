package com.lagradost.cloudstream3.ui.player

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount

internal enum class TrackLanguageOrder(private val key: String) {
    Audio("audio_language_order"),
    Subtitles("subtitle_language_order");

    fun path(account: String) = "$account/$key"

    fun read(account: String = currentAccount): List<String> =
        decode(getKey<String>(path(account)))

    fun save(account: String, tags: List<String>) {
        setKey(path(account), tags.joinToString(","))
    }

    companion object {
        fun decode(value: String?): List<String> = value.orEmpty().split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }
}

/** Language rank takes precedence over origin. Preserve the player's order within a rank. */
internal fun <T : Any> selectByLanguage(
    languages: List<String>,
    tracks: List<T>,
    matches: (T, String) -> Boolean,
    preferred: (T) -> Boolean,
): T? {
    for (language in languages) {
        val candidates = tracks.filter { matches(it, language) }
        if (candidates.isNotEmpty()) {
            return candidates.firstOrNull(preferred) ?: candidates.first()
        }
    }
    return null
}
