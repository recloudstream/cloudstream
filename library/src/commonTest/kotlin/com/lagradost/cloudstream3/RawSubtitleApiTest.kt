@file:OptIn(Prerelease::class)

package com.lagradost.cloudstream3

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RawSubtitleApiTest {
    @Test
    fun subtitleFileFromUrlKeepsExistingBehavior() = runTest {
        val subtitle = newSubtitleFile("English", "https://example.com/en.srt") {
            headers = mapOf("Referer" to "https://example.com")
        }

        assertEquals("https://example.com/en.srt", subtitle.url)
        assertEquals(mapOf("Referer" to "https://example.com"), subtitle.headers)
        assertNull(subtitle.data)
        assertEquals("en", subtitle.langTag)
    }

    @Test
    fun subtitleFileFromRawTextDoesNotNeedUrl() = runTest {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
        val subtitle = newSubtitleFile("English", data = srt) {
            headers = mapOf("X-Test" to "1")
        }

        assertEquals("", subtitle.url)
        assertEquals(srt, subtitle.data)
        assertEquals(mapOf("X-Test" to "1"), subtitle.headers)
        assertEquals(srt, subtitle.copy().data)
    }
}
