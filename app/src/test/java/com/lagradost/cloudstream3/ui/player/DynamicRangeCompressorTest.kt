package com.lagradost.cloudstream3.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class DynamicRangeCompressorTest {
    private fun configure(compressor: DynamicRangeCompressor) {
        compressor.configure(AudioFormat(48000, 1, C.ENCODING_PCM_16BIT))
        compressor.flush()
    }

    private fun process(compressor: DynamicRangeCompressor, samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { input.putShort(it) }
        input.flip()
        compressor.queueInput(input)
        val output = compressor.getOutput()
        return ShortArray(samples.size) { output.getShort() }
    }

    @Test
    fun `flush keeps envelope so gain does not jump at speed transition`() {
        val compressor = DynamicRangeCompressor().apply {
            enabled = true
            threshold = -24f
            ratio = 8f
            attackMs = 5f
            releaseMs = 400f
            makeupGain = 12f
        }
        configure(compressor)

        val settled = process(compressor, ShortArray(4800) { 10000.toShort() }).last()
        compressor.flush()
        val afterFlush = process(compressor, shortArrayOf(10000.toShort())).single()

        assertTrue(abs(afterFlush.toInt() - settled.toInt()) <= 2)
    }

    @Test
    fun `positive clipped sample does not wrap to negative`() {
        val compressor = DynamicRangeCompressor().apply {
            enabled = true
            threshold = 0f
            ratio = 1f
            attackMs = 400f
            releaseMs = 400f
            makeupGain = 24f
        }
        configure(compressor)

        val output = process(compressor, shortArrayOf(Short.MAX_VALUE)).single()

        assertEquals(Short.MAX_VALUE.toInt(), output.toInt())
    }
}
