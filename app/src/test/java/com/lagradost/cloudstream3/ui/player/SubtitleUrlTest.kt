package com.lagradost.cloudstream3.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleUrlTest {
    @Test
    fun `http and https urls use the online data source`() {
        assertTrue(PlayerSubtitleHelper.isRemoteSubtitleUrl("http://example.com/sub.srt"))
        assertTrue(PlayerSubtitleHelper.isRemoteSubtitleUrl("https://example.com/sub.vtt"))
        assertTrue(PlayerSubtitleHelper.isRemoteSubtitleUrl("HTTPS://example.com/sub.vtt"))
    }

    @Test
    fun `local urls use the offline data source`() {
        assertFalse(PlayerSubtitleHelper.isRemoteSubtitleUrl("file:///data/user/0/app/cache/sub.srt"))
        assertFalse(PlayerSubtitleHelper.isRemoteSubtitleUrl("content://com.android.providers/sub.srt"))
        assertFalse(PlayerSubtitleHelper.isRemoteSubtitleUrl("/storage/emulated/0/sub.srt"))
    }
}
