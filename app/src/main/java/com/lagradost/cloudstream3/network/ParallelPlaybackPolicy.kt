package com.lagradost.cloudstream3.network

/** Pure policy/parsing helpers for the opt-in parallel direct-video data source. */
internal object ParallelPlaybackPolicy {
    const val CHUNK_BYTES = 2 * 1024 * 1024
    const val HIGH_RAM_MIN_TOTAL_MB = 5000L

    data class ContentRange(val start: Long, val end: Long, val total: Long)

    fun workerCount(
        isLowRamDevice: Boolean,
        totalRamMb: Long,
        isMobileData: Boolean,
        isTelevision: Boolean = false,
    ): Int = when {
        isLowRamDevice || isMobileData || isTelevision -> 4
        totalRamMb >= HIGH_RAM_MIN_TOTAL_MB -> 16
        else -> 8
    }

    fun parseContentRange(header: String?): ContentRange? {
        val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
            .find(header ?: return null) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start < 0L || end < start || total <= end) return null
        return ContentRange(start, end, total)
    }
}
