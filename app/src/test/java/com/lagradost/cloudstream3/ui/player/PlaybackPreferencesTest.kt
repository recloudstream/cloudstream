package com.lagradost.cloudstream3.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreferencesTest {
    @Test
    fun samePlayerFollowsProfileSwitchesForBothSeriesTracks() {
        var selected = "0"
        val saved = mutableMapOf<String, String>()
        val profiles = ActivePlaybackProfile(
            selected = { selected },
            create = { account ->
                PlaybackPreferences(account, saved::get) { key, value -> saved[key] = value }
            },
        )
        fun saveTracks(audio: String, subtitle: String) {
            val prefs = profiles.current()
            val key = prefs.seriesKey("provider", 42)
            prefs.save(key, "audio", audio)
            prefs.save(key, "subtitle", subtitle)
        }
        fun readTracks(): Pair<String?, String?> {
            val prefs = profiles.current()
            val key = prefs.seriesKey("provider", 42)
            return prefs.series(key, "audio") to prefs.series(key, "subtitle")
        }

        saveTracks("ar", "en")
        selected = "1"
        assertEquals(null to null, readTracks())
        saveTracks("ja", PlaybackPreferences.OFF)
        selected = "0"
        assertEquals("ar" to "en", readTracks())
        selected = "1"
        assertEquals("ja" to PlaybackPreferences.OFF, readTracks())
    }

    @Test
    fun automaticSubtitleImportsNeverCountAsManualPicks() {
        for (flags in 0..7) {
            assertFalse(PlaybackPreferences.isManualSubtitleImport(
                explicitlyPicked = false,
                seriesMemory = flags and 1 != 0,
                hideMatchingAudio = flags and 2 != 0,
                orderedSubtitles = flags and 4 != 0,
            ))
        }
    }

    @Test
    fun explicitImportsRespectEnabledOptionsAndKeepLegacyDefaults() {
        assertTrue(PlaybackPreferences.isManualSubtitleImport(true, true, false, false))
        assertTrue(PlaybackPreferences.isManualSubtitleImport(true, false, true, false))
        assertTrue(PlaybackPreferences.isManualSubtitleImport(true, false, false, true))
        assertFalse(PlaybackPreferences.isManualSubtitleImport(true, false, false, false))
    }

    @Test
    fun seriesKeysSeparateProvidersProfilesAndTitles() {
        val a = PlaybackPreferences("0")
        val b = PlaybackPreferences("1")
        assertEquals(4, setOf(
            a.seriesKey("provider", 1), a.seriesKey("provider", 2),
            b.seriesKey("provider", 1), a.seriesKey("other", 1),
        ).size)
    }

    @Test
    fun seriesLanguageComesBeforeProfileFallbacksWithoutDuplicates() {
        val defaults = listOf("ar", "en", "ja")
        assertEquals(listOf("EN", "ar", "ja"), PlaybackPreferences.ranked("EN", defaults))
        assertEquals(defaults, PlaybackPreferences.ranked(null, defaults))
    }

    @Test
    fun newSeriesFallsBackToTheProfileLanguageWhenNoOrderExists() {
        assertEquals(listOf("ar"), PlaybackPreferences.seriesAudioOrder(null, emptyList(), "ar"))
        assertEquals(listOf("en"), PlaybackPreferences.seriesAudioOrder("", emptyList(), "en"))
        assertTrue(PlaybackPreferences.seriesAudioOrder(null, emptyList(), null).isEmpty())
        assertTrue(PlaybackPreferences.seriesAudioOrder(null, emptyList(), "und").isEmpty())
    }

    @Test
    fun explicitSeriesAndProfileOrdersTakePrecedenceOverLegacyAudio() {
        val order = listOf("ja", "en")
        assertEquals(order, PlaybackPreferences.seriesAudioOrder(null, order, "ar"))
        assertEquals(listOf("fr"), PlaybackPreferences.seriesAudioOrder("fr", emptyList(), "ar"))
        assertEquals(listOf("en", "ja"), PlaybackPreferences.seriesAudioOrder("en", order, "ar"))
    }

    @Test
    fun subtitleHidingRequiresAnExplicitPrimaryLanguageEvenWithLegacyAudio() {
        val order = emptyList<String>()
        assertEquals(listOf("ar"), PlaybackPreferences.seriesAudioOrder(null, order, "ar"))
        assertNull(PlaybackPreferences.primaryLanguage(order))
        assertNull(PlaybackPreferences.primaryLanguage(listOf("und")))
        assertNull(PlaybackPreferences.primaryLanguage(listOf(" ")))
        val primary = PlaybackPreferences.primaryLanguage(listOf("ar", "en"))
        assertTrue(PlaybackPreferences.matchesPrimary("ar-EG", primary))
        assertFalse(PlaybackPreferences.matchesPrimary("en", primary))
    }

    @Test
    fun languageMatchingAcceptsRegionalTagsButNeverUnknownAudio() {
        assertTrue(PlaybackPreferences.matchesPrimary("ar-EG", "AR"))
        assertFalse(PlaybackPreferences.matchesPrimary("en", "ar"))
        assertFalse(PlaybackPreferences.matchesPrimary(null, null))
        assertFalse(PlaybackPreferences.matchesPrimary("und", "und"))
    }

    @Test
    fun channelPreferenceRespectsLanguageAndRole() {
        assertTrue(PlaybackPreferences.preferChannels(6, "en", 1, 6, "en", 1))
        assertTrue(PlaybackPreferences.preferChannels(2, "ar", 0, 2, "ar", 0))
        assertFalse(PlaybackPreferences.preferChannels(6, "en", 1, 6, "ar", 1))
        assertFalse(PlaybackPreferences.preferChannels(6, "en", 1, 6, "en", 2))
        assertFalse(PlaybackPreferences.preferChannels(6, null, 0, 6, null, 0))
        assertFalse(PlaybackPreferences.preferChannels(0, "en", 0, 2, "en", 0))
    }
}
