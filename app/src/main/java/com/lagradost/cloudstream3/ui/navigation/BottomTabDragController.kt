package com.lagradost.cloudstream3.ui.navigation

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.lagradost.cloudstream3.R
import kotlin.math.abs

/** Phone-only live drag feedback for the bottom bar and the active navigation surface. */
internal class BottomTabDragController(
    private val bar: BottomNavigationView,
    private val navController: NavController,
    private val isEnabled: () -> Boolean,
    private val animationMode: () -> String,
    private val onDragProgress: (Float) -> Unit,
    private val onDragFinished: (Boolean) -> Unit,
    private val onSelected: (Int) -> Boolean,
) : View.OnTouchListener {
    private val tabIds = intArrayOf(
        R.id.navigation_home,
        R.id.navigation_search,
        R.id.navigation_library,
        R.id.navigation_settings,
    )
    private val slop = bar.resources.displayMetrics.density * 8f
    private val indicator = DragIndicator(bar)
    private var downX = 0f
    private var downY = 0f
    private var startPosition = 0f
    private var lastPosition = 0f
    private var dragging = false
    private var originalItemBackground: Drawable? = null

    init {
        indicator.setBounds(0, 0, bar.width, bar.height)
        bar.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            indicator.setBounds(0, 0, right - left, bottom - top)
            attachTabTouchTargets()
        }
        bar.overlay.add(indicator)
        bar.post { attachTabTouchTargets() }
    }

    private fun attachTabTouchTargets() {
        val menu = bar.getChildAt(0) as? android.view.ViewGroup ?: return
        for (index in 0 until minOf(menu.childCount, tabIds.size)) {
            menu.getChildAt(index).setOnTouchListener(this)
        }
    }

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        val location = IntArray(2)
        bar.getLocationOnScreen(location)
        val x = event.rawX - location[0]
        val y = event.rawY - location[1]
        if (!isEnabled()) {
            if (dragging) onDragFinished(false)
            finishVisuals()
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                startPosition = currentTabIndex().toFloat()
                lastPosition = startPosition
                dragging = false
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX
                if (!dragging && abs(dx) > slop && abs(y - downY) * 1.2f < abs(dx)) {
                    dragging = true
                    indicator.visible = true
                    originalItemBackground = bar.itemBackground
                    bar.itemBackground = null
                    bar.parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (!dragging) return false
                lastPosition = BottomTabDragPosition.position(
                    startPosition.toInt(), dx, (bar.width.toFloat() / tabIds.size), tabIds.size
                )
                indicator.position = lastPosition
                indicator.invalidateSelf()
                // A lightweight page preview follows the same normalized tab position.
                onDragProgress(lastPosition)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                val targetIndex = if (event.actionMasked == MotionEvent.ACTION_UP) {
                    BottomTabDragPosition.target(lastPosition, tabIds.size)
                } else currentTabIndex()
                settleIndicator(targetIndex, navigate = event.actionMasked == MotionEvent.ACTION_UP)
                return true
            }
        }
        return dragging
    }

    private fun currentTabId(): Int = tabIds.firstOrNull { id ->
        navController.currentDestination?.hierarchy?.any { it.id == id } == true
    } ?: R.id.navigation_home

    private fun currentTabIndex(): Int = tabIds.indexOf(currentTabId()).coerceAtLeast(0)

    private fun settleIndicator(targetIndex: Int, navigate: Boolean) {
        val targetPosition = targetIndex.coerceIn(tabIds.indices).toFloat()
        val targetId = tabIds[targetIndex.coerceIn(tabIds.indices)]
        val shouldNavigate = navigate && (targetId != currentTabId() ||
            navController.currentDestination?.id != targetId)
        val didNavigate = shouldNavigate && onSelected(targetId)
        val settlePosition = if (shouldNavigate && !didNavigate) currentTabIndex().toFloat() else targetPosition
        onDragFinished(didNavigate)
        val mode = animationMode()
        val (durationMs, interpolatorRes) = when (mode) {
            "elastic" -> 500L to R.interpolator.bottom_nav_elastic_spring
            "spring" -> 420L to R.interpolator.bottom_nav_spring
            "soft" -> 380L to R.interpolator.bottom_nav_soft
            "smooth" -> 300L to android.R.interpolator.decelerate_quad
            else -> 0L to 0
        }
        if (durationMs == 0L) {
            indicator.position = settlePosition
            indicator.invalidateSelf()
            finishVisuals()
            return
        }
        ValueAnimator.ofFloat(indicator.position, settlePosition).apply {
            duration = durationMs
            interpolator = if (interpolatorRes == 0) android.view.animation.DecelerateInterpolator()
                else android.view.animation.AnimationUtils.loadInterpolator(bar.context, interpolatorRes)
            addUpdateListener {
                indicator.position = it.animatedValue as Float
                indicator.invalidateSelf()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    finishVisuals()
                }
            })
            start()
        }
    }

    private fun finishVisuals() {
        dragging = false
        originalItemBackground?.let { bar.itemBackground = it }
        originalItemBackground = null
        indicator.position = currentTabIndex().toFloat()
        indicator.visible = false
        indicator.invalidateSelf()
        bar.parent?.requestDisallowInterceptTouchEvent(false)
    }

    private class DragIndicator(private val owner: BottomNavigationView) : Drawable() {
        var position: Float = 0f
        var visible: Boolean = false
            set(value) {
                field = value
                invalidateSelf()
            }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = runCatching {
                val attrs = intArrayOf(com.lagradost.cloudstream3.R.attr.colorPrimary)
                val typed = owner.context.obtainStyledAttributes(attrs)
                val value = typed.getColor(0, Color.MAGENTA)
                typed.recycle()
                value
            }.getOrDefault(Color.MAGENTA)
            alpha = 115
        }
        private val rect = RectF()
        override fun draw(canvas: Canvas) {
            if (!visible || owner.width <= 0 || owner.height <= 0) return
            val cellWidth = owner.width.toFloat() / 4f
            val insetX = owner.resources.displayMetrics.density * 10f
            val insetY = owner.resources.displayMetrics.density * 12f
            val left = position * cellWidth + insetX
            rect.set(left, insetY, left + cellWidth - insetX * 2f, owner.height - insetY)
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
}
