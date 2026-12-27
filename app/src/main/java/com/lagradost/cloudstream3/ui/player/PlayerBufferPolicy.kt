package com.lagradost.cloudstream3.ui.player

/**
 * Pure Auto-buffer policy for ExoPlayer. Only High-RAM, non-low-RAM, unmetered devices receive
 * the larger lookahead. Explicit user buffer values always win.
 */
internal object PlayerBufferPolicy {
    const val HIGH_RAM_MIN_TOTAL_MB = 5000L
    const val HIGH_SPEED_AUTO_TARGET_BYTES = 64 * 1024 * 1024
    const val HIGH_SPEED_AUTO_MAX_BUFFER_MS = 90_000

    fun shouldTuneAuto(
        isLowRamDevice: Boolean,
        totalRamMb: Long,
        isMobileData: Boolean,
    ): Boolean = !isLowRamDevice && totalRamMb >= HIGH_RAM_MIN_TOTAL_MB && !isMobileData

    fun resolveBuffer(
        configuredTargetBytes: Long,
        configuredMaxBufferMs: Long,
        isLowRamDevice: Boolean,
        totalRamMb: Long,
        isMobileData: Boolean,
        defaultTargetBytes: Int,
        defaultMaxBufferMs: Int,
    ): Pair<Int, Int> {
        val tuneAuto = shouldTuneAuto(isLowRamDevice, totalRamMb, isMobileData)
        val targetBytes = when {
            configuredTargetBytes > 0L -> configuredTargetBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            tuneAuto -> HIGH_SPEED_AUTO_TARGET_BYTES
            else -> defaultTargetBytes
        }
        val maxBufferMs = when {
            configuredMaxBufferMs > 0L -> configuredMaxBufferMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            tuneAuto -> HIGH_SPEED_AUTO_MAX_BUFFER_MS
            else -> defaultMaxBufferMs
        }
        return targetBytes to maxBufferMs
    }
}
