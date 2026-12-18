package com.lagradost.cloudstream3.ui.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** In-memory, downsampled snapshots used only while the user scrubs between bottom tabs. */
internal class BottomTabPreviewDrawable(
    private val pageBitmaps: Array<Bitmap?>,
    private val pageTitles: Array<String>,
    private val resourcesDensity: Float,
) : Drawable() {
    var position: Float = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) return
        val save = canvas.save()
        canvas.clipRect(bounds)
        for (index in pageBitmaps.indices) {
            val left = bounds.left + (index - position) * width
            if (left >= bounds.right || left + width <= bounds.left) continue
            dst.set(left, bounds.top.toFloat(), left + width, bounds.bottom.toFloat())
            val bitmap = pageBitmaps[index]
            if (bitmap != null && !bitmap.isRecycled) {
                canvas.drawBitmap(bitmap, null, dst, paint)
            } else {
                paint.color = Color.rgb(17, 17, 20)
                canvas.drawRect(dst, paint)
                paint.color = Color.rgb(244, 243, 248)
                paint.textSize = 24f * resourcesDensity
                paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                canvas.drawText(pageTitles[index], left + 24f * resourcesDensity,
                    bounds.top + 52f * resourcesDensity, paint)
                paint.color = Color.rgb(50, 50, 57)
                paint.strokeWidth = resourcesDensity
                canvas.drawLine(left + 20f * resourcesDensity, bounds.top + 80f * resourcesDensity,
                    left + width - 20f * resourcesDensity, bounds.top + 80f * resourcesDensity, paint)
                paint.color = Color.rgb(29, 29, 34)
                for (row in 0..3) {
                    val top = bounds.top + (110f + row * 72f) * resourcesDensity
                    canvas.drawRoundRect(left + 20f * resourcesDensity, top,
                        left + width - 20f * resourcesDensity, top + 54f * resourcesDensity,
                        14f * resourcesDensity, 14f * resourcesDensity, paint)
                }
            }
        }
        canvas.restoreToCount(save)
    }


    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
