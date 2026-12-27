package com.lagradost.cloudstream3.ui.player

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Normalizes HTTP(S) URLs from providers before ExoPlayer/Cronet parses them. */
internal object PlayerUrlUtils {
    fun normalizeHttpUrl(rawUrl: String): String {
        if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) return rawUrl
        // OkHttp canonicalizes raw spaces, brackets and other path/query characters while
        // preserving existing percent-escapes and signed-query semantics.
        return rawUrl.toHttpUrlOrNull()?.toString() ?: rawUrl
    }
}
