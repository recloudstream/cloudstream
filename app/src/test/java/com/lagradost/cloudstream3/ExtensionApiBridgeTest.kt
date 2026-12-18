@file:OptIn(com.lagradost.cloudstream3.Prerelease::class)

package com.lagradost.cloudstream3

import androidx.media3.common.MimeTypes
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.PlayerSubtitleHelper
import com.lagradost.cloudstream3.ui.player.SubtitleOrigin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun disabledSearchProviderIsNotSearched() = runBlocking {
        var searchCalls = 0
        var quickSearchCalls = 0
        val api = object : MainAPI() {
            override var name = "NoSearch"
            override var mainUrl = "https://example.com"
            override val hasSearchSupport = false
            override suspend fun search(query: String): List<SearchResponse>? {
                searchCalls++
                return emptyList()
            }

            override suspend fun quickSearch(query: String): List<SearchResponse>? {
                quickSearchCalls++
                return emptyList()
            }
        }
        val repo = APIRepository(api)

        assertTrue(repo.search("query", 1) is Resource.Success)
        assertTrue(repo.quickSearch("query") is Resource.Success)
        assertEquals(0, searchCalls)
        assertEquals(0, quickSearchCalls)
    }
}
