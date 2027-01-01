package com.lagradost.cloudstream3.ui.glass

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ScrollView
import androidx.cardview.widget.CardView
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.preference.PreferenceFragmentCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.lagradost.cloudstream3.R

/** Memasang gaya kaca pada view yang dibuat fragment (toolbar, kartu, panel pengaturan). */
object GlassStyler : FragmentManager.FragmentLifecycleCallbacks() {

    override fun onFragmentViewCreated(
        fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?
    ) {
        if (f is PreferenceFragmentCompat) f.listView?.addItemDecoration(GlassPanelDecoration())
        style(v)
    }

    /** Aman dipanggil berulang, mis. setelah pengaturan kaca diubah. */
    fun style(view: View) {
        when (view) {
            is MaterialToolbar -> toolbar(view)
            is CardView -> card(view)
            is RecyclerView -> recycler(view)
            is ScrollView, is NestedScrollView -> FloatingTabBar.current?.watch(view)
            is FloatingActionButton, is ExtendedFloatingActionButton -> FloatingTabBar.current?.watch(view)
        }
        if (view is ViewGroup) view.children.forEach(::style)
    }

    private fun toolbar(view: MaterialToolbar) {
        @Suppress("UNCHECKED_CAST")
        val saved = view.getTag(R.id.glass_original) as? Array<Drawable?>
        if (Glass.style(GlassPart.TOP_BAR).enabled) {
            if (saved == null) {
                view.setTag(R.id.glass_original, arrayOf(view.background))
                view.background = GlassDrawable(GlassPart.TOP_BAR)
            }
        } else if (saved != null) {
            view.background = saved[0]
            view.setTag(R.id.glass_original, null)
        }
        view.invalidate()
    }

    private fun card(card: CardView) {
        val style = Glass.style(GlassPart.CARD)
        var original = card.getTag(R.id.glass_original) as? android.content.res.ColorStateList
        if (original == null) {
            if (!style.enabled) return
            original = card.cardBackgroundColor
            card.setTag(R.id.glass_original, original)
        }
        if (!style.enabled) {
            card.setCardBackgroundColor(original)
            if (card.foreground is GlassDrawable) card.foreground = null
            return
        }
        val tint = if (style.color != 0) style.color else Glass.accent
        val color = ColorUtils.blendARGB(
            original.defaultColor, tint, style.amount(GlassParam.TINT) * 0.35f
        )
        // kartu transparan tetap transparan
        if (ColorUtils.setAlphaComponent(original.defaultColor, 0) != original.defaultColor) {
            val alpha = 0.35f + style[GlassParam.OPACITY] / 100f * 0.65f
            card.setCardBackgroundColor(ColorUtils.setAlphaComponent(color, (alpha * 255).toInt()))
        }
        // foreground yang sudah ada (mis. bingkai fokus TV) tidak diganti
        val rim = card.foreground
        if (rim == null) {
            card.foreground = GlassDrawable(GlassPart.CARD, rimOnly = true).also { it.fixedRadius = card.radius }
        } else if (rim is GlassDrawable) {
            card.invalidate()
        }
        if (card.isClickable) card.stateListAnimator = if (pressEnabled()) pressAnimator() else null
    }

    fun pressEnabled() = Glass.flag("glass_anim", true) && Glass.flag("glass_touch", true)

    /** Efek tekan: mengecil sedikit, lalu kembali (dengan pantulan kalau spring aktif). */
    fun pressAnimator() = StateListAnimator().apply {
        fun scale(to: Float) = ObjectAnimator.ofPropertyValuesHolder(
            null as Any?,
            PropertyValuesHolder.ofFloat(View.SCALE_X, to),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, to),
        ).apply {
            duration = Glass.duration() / 2
            interpolator = Glass.interpolator()
        }
        addState(intArrayOf(android.R.attr.state_pressed), scale(0.95f))
        addState(intArrayOf(), scale(1f))
    }

    private fun recycler(recycler: RecyclerView) {
        FloatingTabBar.current?.watch(recycler)
        if (recycler.getTag(R.id.glass_original) != null) return
        recycler.setTag(R.id.glass_original, true)
        recycler.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) = style(view)
            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
    }
}

/** Panel kaca di belakang kelompok baris pengaturan (antar judul kategori). */
class GlassPanelDecoration : RecyclerView.ItemDecoration() {
    private val panel = GlassDrawable(GlassPart.SETTINGS)

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (!Glass.style(GlassPart.SETTINGS).enabled) return
        var top = Int.MIN_VALUE
        var bottom = 0
        var left = 0
        var right = 0
        fun flush() {
            if (top != Int.MIN_VALUE) {
                panel.setBounds(left, top, right, bottom)
                panel.draw(canvas)
                top = Int.MIN_VALUE
            }
        }
        for (child in parent.children.sortedBy { it.top }) {
            // judul kategori tidak bisa diklik; baris pengaturan bisa
            if (child.isClickable || child.isFocusable) {
                if (top == Int.MIN_VALUE) {
                    top = child.top
                    left = child.left
                    right = child.right
                }
                bottom = child.bottom
            } else {
                flush()
            }
        }
        flush()
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        if (!Glass.style(GlassPart.SETTINGS).enabled) return
        val margin = (10 * Glass.density).toInt()
        outRect.left = margin
        outRect.right = margin
    }
}

/** Blur di belakang dialog / bottom sheet (Android 12+ dengan blur antar-jendela). */
fun Dialog.glassWindow(part: GlassPart) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = window ?: return
    val style = Glass.style(part)
    if (!style.enabled || Glass.quality == GlassQuality.PERFORMANCE) return
    if (!window.windowManager.isCrossWindowBlurEnabled) return
    val radius = (style.amount(GlassParam.BLUR) * 45 * Glass.density).toInt()
    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    window.attributes = window.attributes.apply { blurBehindRadius = radius }
    val background = window.decorView.background.let { (it as? InsetDrawable)?.drawable ?: it }
    if (background is GlassDrawable) {
        background.windowBlurred = true
        window.setBackgroundBlurRadius(radius)
        background.invalidateSelf()
    }
}
