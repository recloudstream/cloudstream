package com.lagradost.cloudstream3.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackLanguageOrderTest {
    @Test
    fun profilesAndTrackTypesHaveSeparateKeys() {
        val audio = TrackLanguageOrder.Audio
        assertNotEquals(audio.path("1"), audio.path("2"))
        assertNotEquals(audio.path("1"), TrackLanguageOrder.Subtitles.path("1"))
    }

    @Test
    fun emptyOrUnsetOrderKeepsLegacySelection() {
        assertEquals(emptyList<String>(), TrackLanguageOrder.decode(null))
        assertEquals(emptyList<String>(), TrackLanguageOrder.decode(""))
    }

    @Test
    fun keepsRegionalTagsAndFirstOccurrence() {
        assertEquals(listOf("pt-BR", "pt", "en"), TrackLanguageOrder.decode("pt-BR,pt,,PT-br, en"))
    }

    private fun pick(vararg tracks: String) = selectByLanguage(
        listOf("ar", "en"), tracks.toList(),
        matches = { track, tag -> track.substringBefore(':') == tag },
        preferred = { it.endsWith(":local") },
    )

    @Test
    fun ranksLanguagesBeforeDownloadsAndKeepsStableTies() {
        assertEquals("ar:first", pick("en:local", "ar:first", "ar:second"))
        assertEquals("ar:local", pick("ar:first", "ar:local"))
    }

    @Test
    fun fallsBackOnlyToListedLanguages() {
        assertEquals("en:online", pick("ja:local", "en:online"))
        assertNull(pick("ja:local"))
        assertNull(pick())
    }
}
