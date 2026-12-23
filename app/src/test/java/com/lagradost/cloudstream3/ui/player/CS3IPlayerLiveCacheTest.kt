package com.lagradost.cloudstream3.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class CS3IPlayerLiveCacheTest {
    @Test
    fun `only on demand playback uses configured cache and buffer limits`() {
        val cacheSize = 10L * 1024L * 1024L
        assertFalse(CS3IPlayer.shouldUseDiskCache(isLive = true, simpleCacheSize = cacheSize))
        assertTrue(CS3IPlayer.shouldUseDiskCache(isLive = false, simpleCacheSize = cacheSize))
        assertFalse(CS3IPlayer.shouldUseDiskCache(isLive = false, simpleCacheSize = 0L))

        val live = CS3IPlayer.createLoadControl(cacheSize, videoBufferMs = 10_000L, isLive = true)
        val vod = CS3IPlayer.createLoadControl(cacheSize, videoBufferMs = 90_000L, isLive = false)
        val targetBytes = DefaultLoadControl::class.java.getDeclaredField("targetBufferBytesOverwrite")
            .apply { isAccessible = true }
        val maxBufferUs = DefaultLoadControl::class.java.getDeclaredField("maxBufferUs")
            .apply { isAccessible = true }
        assertEquals(DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES, targetBytes.getInt(live))
        assertEquals(DefaultLoadControl.DEFAULT_MAX_BUFFER_MS * 1000L, maxBufferUs.getLong(live))
        assertEquals(cacheSize.toInt(), targetBytes.getInt(vod))
        assertEquals(90_000_000L, maxBufferUs.getLong(vod))
    }
}
