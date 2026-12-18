package com.lagradost.cloudstream3.ui.download

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.format.Formatter
import android.util.AttributeSet
import android.view.View
import com.google.android.material.color.MaterialColors
import com.lagradost.cloudstream3.R
import kotlin.math.min

/** Phone storage graphic; the same disjoint segments as the existing storage bar. */
class StorageRingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private var used = 0L
    private var app = 0L
    private var free = 0L

    fun setStorage(usedBytes: Long, appBytes: Long, freeBytes: Long) {
        used = usedBytes.coerceAtLeast(0L)
        app = appBytes.coerceIn(0L, used)
        free = freeBytes.coerceAtLeast(0L)
        val total = if (Long.MAX_VALUE - used < free) Long.MAX_VALUE else used + free
        contentDescription = Formatter.formatShortFileSize(context, total)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val stroke = 7f * resources.displayMetrics.density
        val radius = (size - stroke) / 2f
        val cx = width / 2f
        val cy = height / 2f
        bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.BUTT
        paint.color = MaterialColors.getColor(this, R.attr.grayTextColor)
        canvas.drawOval(bounds, paint)
        val total = used.toDouble() + free.toDouble()
        if (total > 0.0) {
            val otherSweep = ((used - app).toDouble() / total * 360.0).toFloat()
            val appSweep = (app.toDouble() / total * 360.0).toFloat()
            paint.color = MaterialColors.getColor(this, R.attr.white)
            canvas.drawArc(bounds, -90f, otherSweep, false, paint)
            paint.color = MaterialColors.getColor(this, R.attr.colorPrimary)
            canvas.drawArc(bounds, -90f + otherSweep, appSweep, false, paint)
        }
        val totalBytes = if (Long.MAX_VALUE - used < free) Long.MAX_VALUE else used + free
        paint.style = Paint.Style.FILL
        paint.color = MaterialColors.getColor(this, R.attr.textColor)
        paint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        paint.textSize = 11f * resources.displayMetrics.scaledDensity
        paint.textAlign = Paint.Align.CENTER
        val text = Formatter.formatShortFileSize(context, totalBytes)
        val maxWidth = (size - 2f * stroke - 4f * resources.displayMetrics.density).coerceAtLeast(0f)
        if (paint.measureText(text) > maxWidth && paint.measureText(text) > 0f) {
            paint.textSize *= maxWidth / paint.measureText(text)
        }
        canvas.drawText(text, cx, cy - (paint.ascent() + paint.descent()) / 2f, paint)
    }
}
