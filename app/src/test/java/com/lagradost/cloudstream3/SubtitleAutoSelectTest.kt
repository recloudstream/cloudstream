package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.player.SubtitleData
import com.lagradost.cloudstream3.ui.player.SubtitleOrigin
import com.lagradost.cloudstream3.ui.player.shouldAutoSelectSubtitles
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Auto-select must never replace a subtitle that the user picked explicitly. */
class SubtitleAutoSelectTest {
    private fun subtitle(origin: SubtitleOrigin, name: String) = SubtitleData(
        originalName = name,
        nameSuffix = "",
        url = "https://example.com/$name.srt",
        origin = origin,
        mimeType = "application/x-subrip",
        headers = emptyMap(),
        languageCode = null
    )

    @Test
    fun `keeps subtitle picked from Load from Internet`() {
        val picked = subtitle(SubtitleOrigin.URL, "Picked from internet")
        assertFalse(shouldAutoSelectSubtitles(setOf(picked), userPickedSubtitle = true))
    }

    @Test
    fun `keeps subtitle picked from a downloaded file`() {
        val picked = subtitle(SubtitleOrigin.DOWNLOADED_FILE, "Picked from file")
        assertFalse(shouldAutoSelectSubtitles(setOf(picked), userPickedSubtitle = true))
    }

    @Test
    fun `auto selects subtitles that arrive from a provider`() {
        val providerSub = subtitle(SubtitleOrigin.URL, "Provider")
        assertTrue(shouldAutoSelectSubtitles(setOf(providerSub), userPickedSubtitle = false))
    }

    @Test
    fun `auto selects subtitles embedded in the video`() {
        val embedded = subtitle(SubtitleOrigin.EMBEDDED_IN_VIDEO, "Embedded")
        assertTrue(shouldAutoSelectSubtitles(setOf(embedded), userPickedSubtitle = false))
    }

    @Test
    fun `keeps downloaded subtitle when no explicit pick was flagged`() {
        val downloaded = subtitle(SubtitleOrigin.DOWNLOADED_FILE, "Downloaded")
        assertFalse(shouldAutoSelectSubtitles(setOf(downloaded), userPickedSubtitle = false))
    }
}
