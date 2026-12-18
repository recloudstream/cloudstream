package com.lagradost.cloudstream3.ui.navigation

import kotlin.math.floor

/** Position math for dragging the phone bottom bar; independent of view lifecycles. */
internal object BottomTabDragPosition {
    /** One item width of horizontal travel corresponds to one tab. */
    fun position(start: Int, deltaX: Float, itemWidth: Float, count: Int): Float {
        require(count > 0)
        require(start in 0 until count)
        if (!deltaX.isFinite() || !itemWidth.isFinite() || itemWidth <= 0f) return start.toFloat()
        return (start + deltaX / itemWidth).coerceIn(0f, (count - 1).toFloat())
    }

    /** Release settles at the nearest tab, with a half-way tie going forward. */
    fun target(position: Float, count: Int): Int {
        require(count > 0)
        if (!position.isFinite()) return 0
        return floor(position.coerceIn(0f, (count - 1).toFloat()) + 0.5f).toInt()
    }
}
