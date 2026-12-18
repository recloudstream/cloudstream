package com.lagradost.cloudstream4.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import java.util.WeakHashMap

/** Phone dialog blur. Uses a temporary, in-memory snapshot only if system blur is disabled. */
object PhoneDialogBlur {
    private val pending = WeakHashMap<Window, Boolean>()

    private fun findActivity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        return current as? Activity
    }

    fun apply(dialog: Window, context: Context) {
        // Keep a subtle dim as a fallback on Android versions/devices where
        // cross-window blur is unavailable. Clearing DIM_BEHIND can also make
        // FLAG_BLUR_BEHIND ineffective on some vendor window managers.
        dialog.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.attributes = dialog.attributes.apply { dimAmount = 0.18f }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val activity = findActivity(context) ?: return
        // Keep the backdrop softly diffused rather than heavily blurred. A smaller
        // radius reduces the GPU work of system and RenderEffect blur alike.
        val radius = 10f * activity.resources.displayMetrics.density
        if (activity.windowManager.isCrossWindowBlurEnabled) {
            dialog.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            dialog.attributes = dialog.attributes.apply { blurBehindRadius = radius.toInt() }
            return
        }
        dialog.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        if (pending.containsKey(dialog) || activity.isFinishing || activity.isDestroyed ||
            activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.width <= 0 || content.height <= 0) return
        val decor = dialog.decorView
        if (!decor.isAttachedToWindow) return
        pending[dialog] = true
        val windowLocation = IntArray(2)
        val contentLocation = IntArray(2)
        activity.window.decorView.getLocationInWindow(windowLocation)
        content.getLocationInWindow(contentLocation)
        val left = contentLocation[0] - windowLocation[0]
        val top = contentLocation[1] - windowLocation[1]
        val rect = Rect(left, top, left + content.width, top + content.height)
        // PixelCopy requires the destination bitmap to cover the requested source rect.
        // Copy at native dimensions, then downsample for a cheaper full-window blur layer.
        val sourceBitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
        var blurBitmap: Bitmap? = null
        var overlay: ImageView? = null
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                overlay?.let { content.overlay.remove(it) }
                overlay = null
                blurBitmap?.let { if (!it.isRecycled) it.recycle() }
                blurBitmap = null
                pending.remove(dialog)
                v.removeOnAttachStateChangeListener(this)
            }
        }
        decor.addOnAttachStateChangeListener(listener)
        try {
            PixelCopy.request(activity.window, rect, sourceBitmap, { result ->
                if (result != PixelCopy.SUCCESS || !decor.isAttachedToWindow || activity.isDestroyed) {
                    sourceBitmap.recycle()
                    // Keep the detach listener so recomposition does not retry repeatedly.
                } else {
                    // A lower-resolution backdrop is sufficient at this blur radius
                    // and cuts the long-lived overlay bitmap to about one ninth.
                    val scaledWidth = (content.width / 6).coerceAtLeast(1)
                    val scaledHeight = (content.height / 6).coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(sourceBitmap, scaledWidth, scaledHeight, true)
                    if (scaled !== sourceBitmap) sourceBitmap.recycle()
                    blurBitmap = scaled
                    val image = ImageView(activity).apply {
                        setImageBitmap(scaled)
                        scaleType = ImageView.ScaleType.FIT_XY
                        setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
                        layout(0, 0, content.width, content.height)
                    }
                    overlay = image
                    content.overlay.add(image)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: RuntimeException) {
            if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
            // The listener clears the pending marker when the dialog closes.
        }
    }
}
