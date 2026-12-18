@file:OptIn(com.lagradost.cloudstream3.Prerelease::class)

package com.lagradost.cloudstream3

import androidx.media3.common.MimeTypes
import com.lagradost.cloudstream3.ui.player.PlayerSubtitleHelper
import com.lagradost.cloudstream3.ui.player.SubtitleOrigin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtensionApiBridgeTest {
    @Test
    fun rawSubtitleTextMapsToRawSubtitleData() = runBlocking {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
        val subtitle = newSubtitleFile("English", data = srt)
        val data = PlayerSubtitleHelper.getSubtitleData(subtitle)

        assertEquals(SubtitleOrigin.RAW, data.origin)
        assertEquals(srt, data.data)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, data.mimeType)
        assertEquals("", data.url)
    }

    @Test
    fun urlSubtitleStillMapsToUrlSubtitleData() = runBlocking {
        val subtitle = newSubtitleFile("English", "https://example.com/en.vtt")
        val data = PlayerSubtitleHelper.getSubtitleData(subtitle)

        assertEquals(SubtitleOrigin.URL, data.origin)
        assertEquals("https://example.com/en.vtt", data.url)
        assertEquals(MimeTypes.TEXT_VTT, data.mimeType)
        assertNull(data.data)
    }
}
