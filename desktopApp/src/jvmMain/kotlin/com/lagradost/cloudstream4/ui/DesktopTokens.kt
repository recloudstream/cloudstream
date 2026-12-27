package com.lagradost.cloudstream4.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Centralized spacing, radius, sizing, motion, and semantic accent tokens
 * for CloudStream Desktop. Keeps all screens on a consistent 4/8dp rhythm
 * with zero ad-hoc hex colors or magic numbers inside components.
 */
object DesktopTokens {
    // 4/8dp spacing rhythm
    val Space1 = 4.dp
    val Space2 = 8.dp
    val Space3 = 12.dp
    val Space4 = 16.dp
    val Space6 = 24.dp
    val Space8 = 32.dp

    // Conservative radii (no oversized pill bloat)
    val RadiusSmall = 6.dp
    val RadiusControl = 8.dp
    val RadiusCard = 10.dp
    val RadiusDialog = 12.dp

    // Desktop layout metrics
    val SidebarWidth = 240.dp
    val MaxProseWidth = 720.dp
    val PageGutter = 24.dp
    val BorderWidth = 1.dp

    // Subtle color/opacity transition timings (100-200ms)
    const val HoverTransitionMs = 140
    const val ScreenFadeMs = 160

    // Semantic rating accent (only used alongside ic_star vector icon)
    val RatingStarColor = Color(0xFFF5BB00)

    // Tabular figures keep live numbers (bytes, speed, ratings) from jittering
    const val TabularNumerals = "tnum"
}

/**
 * Explicit UI state model replacing scattered boolean loading/error flags.
 */
sealed interface LoadState<out T> {
    data object Idle : LoadState<Nothing>
    data object Loading : LoadState<Nothing>
    data class Success<T>(val data: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}
