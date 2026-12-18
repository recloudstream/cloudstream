@file:OptIn(Prerelease::class)

package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.RawM3u8ExtractorLink
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.newM3u8ExtractorLink
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RawM3u8ApiTest {
    @Test
    fun m3u8ExtractorLinkFromRawPlaylist() = runTest {
        val playlist = "#EXTM3U\n#EXTINF:10,\nhttps://example.com/video.m3u8\n"
        val link = newM3u8ExtractorLink(
            source = "Test",
            name = "Test",
            playlist = playlist,
        ) {
            quality = Qualities.P720.value
            headers = mapOf("X-Test" to "1")
        }

        assertIs<RawM3u8ExtractorLink>(link)
        assertEquals(playlist, (link as RawM3u8ExtractorLink).playlist)
        assertEquals(ExtractorLinkType.M3U8, link.type)
        assertEquals(Qualities.P720.value, link.quality)
        assertEquals(mapOf("X-Test" to "1"), link.headers)
        assertTrue(link.url.startsWith("https://cloudstream.invalid/raw-m3u8/"))
    }

    @Test
    fun m3u8ExtractorLinkUsesProvidedBaseUrl() = runTest {
        val playlist = "#EXTM3U\n#EXTINF:10,\nseg.ts\n"
        val link = newM3u8ExtractorLink(
            source = "Test",
            name = "Test",
            playlist = playlist,
            baseUrl = "https://example.com/stream/master.m3u8",
        )

        assertEquals("https://example.com/stream/master.m3u8", link.url)
        assertEquals(ExtractorLinkType.M3U8, link.type)
    }

    @Test
    fun regularExtractorLinkIsStillTypeInferred() = runTest {
        val link = newExtractorLink(
            source = "Test",
            name = "Test",
            url = "https://example.com/master.m3u8",
        )

        assertEquals(ExtractorLinkType.M3U8, link.type)
        assertFalse(link is RawM3u8ExtractorLink)
    }
}
