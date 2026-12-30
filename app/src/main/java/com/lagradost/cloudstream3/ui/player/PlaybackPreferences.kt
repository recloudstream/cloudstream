package com.lagradost.cloudstream3.ui.player

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount

/** A single player can outlive the selected profile. Keep each operation scoped to one account. */
internal class ActivePlaybackProfile(
    private val selected: () -> String = { currentAccount },
    private val create: (String) -> PlaybackPreferences = { PlaybackPreferences(it) },
) {
    private var cached: PlaybackPreferences? = null

    fun current(): PlaybackPreferences {
        val account = selected()
        return cached?.takeIf { it.account == account } ?: create(account).also { cached = it }
    }
}

internal class PlaybackPreferences(
    val account: String,
    private val readSeries: (String) -> String? = { getKey<String>(it) },
    private val writeSeries: (String, String) -> Unit = { path, value -> setKey(path, value) },
) {
    var channels: Int
        get() = getKey<Int>("$account/preferred_channels") ?: 0
        set(value) = setKey("$account/preferred_channels", value)

    var remember: Boolean
        get() = getKey<Boolean>("$account/remember_series_tracks") ?: false
        set(value) = setKey("$account/remember_series_tracks", value)

    var hideSubtitles: Boolean
        get() = getKey<Boolean>("$account/hide_matching_subtitles") ?: false
        set(value) = setKey("$account/hide_matching_subtitles", value)

    fun savedAudioLanguage(): String? = getKey<String>("$account/$PREFERRED_AUDIO_LANGUAGE_KEY")

    fun seriesKey(provider: String, parentId: Int) =
        "$account/series_tracks/${provider.length}:$provider/$parentId"

    fun series(key: String, kind: String): String? = readSeries("$key/$kind")

    fun save(key: String, kind: String, tag: String) {
        writeSeries("$key/$kind", tag)
    }

    companion object {
        const val OFF = "off"

        fun ranked(saved: String?, defaults: List<String>): List<String> =
            if (saved.isNullOrBlank()) defaults
            else (listOf(saved) + defaults).distinctBy { it.lowercase() }

        fun seriesAudioOrder(saved: String?, order: List<String>, legacy: String?): List<String> {
            if (!saved.isNullOrBlank() || order.isNotEmpty()) return ranked(saved, order)
            return listOfNotNull(legacy?.takeIf { it.isNotBlank() && !it.equals("und", true) })
        }

        // The hide option refers to the profile's first choice, never a series override.
        fun primaryLanguage(order: List<String>): String? =
            order.firstOrNull()?.takeIf { it.isNotBlank() && !it.equals("und", true) }

        // Keep the original non-persisting import behavior when all options are off.
        fun isManualSubtitleImport(
            explicitlyPicked: Boolean,
            seriesMemory: Boolean,
            hideMatchingAudio: Boolean,
            orderedSubtitles: Boolean,
        ): Boolean = explicitlyPicked && (seriesMemory || hideMatchingAudio || orderedSubtitles)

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
