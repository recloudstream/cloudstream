package com.lagradost.cloudstream3.ui.player

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount

internal class PlaybackPreferences(private val account: String = currentAccount) {
    var channels: Int
        get() = getKey<Int>("$account/preferred_channels") ?: 0
        set(value) = setKey("$account/preferred_channels", value)

    var remember: Boolean
        get() = getKey<Boolean>("$account/remember_series_tracks") ?: false
        set(value) = setKey("$account/remember_series_tracks", value)

    var hideSubtitles: Boolean
        get() = getKey<Boolean>("$account/hide_matching_subtitles") ?: false
        set(value) = setKey("$account/hide_matching_subtitles", value)

    fun seriesKey(provider: String, parentId: Int) =
        "$account/series_tracks/${provider.length}:$provider/$parentId"

    fun series(key: String, kind: String): String? = getKey<String>("$key/$kind")

    fun save(key: String, kind: String, tag: String) {
        setKey("$key/$kind", tag)
    }

    companion object {
        const val OFF = "off"

        fun ranked(saved: String?, defaults: List<String>): List<String> =
            if (saved.isNullOrBlank()) defaults
            else (listOf(saved) + defaults).distinctBy { it.lowercase() }

        fun matchesPrimary(audio: String?, primary: String?): Boolean {
            fun base(tag: String?) = tag?.substringBefore('-')?.substringBefore('_')?.lowercase()
            val language = base(audio)
            return !language.isNullOrBlank() && language != "und" && language == base(primary)
        }

        fun preferChannels(
            target: Int, language: String?, roles: Int,
            candidateChannels: Int, candidateLanguage: String?, candidateRoles: Int,
        ): Boolean = (target == 2 || target == 6) && target == candidateChannels &&
            !language.isNullOrBlank() && language != "und" &&
            language.equals(candidateLanguage, ignoreCase = true) && roles == candidateRoles
    }
}
