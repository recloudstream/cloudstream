package com.lagradost.cloudstream3.ui.glass

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.widget.ScrollView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.navigation.NavigationBarView
import com.lagradost.cloudstream3.R
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Menjadikan bar navigasi bawah melayang dengan efek kaca (dan rail TV berpanel kaca).
 * Isi layar diperpanjang ke bawah bar, lalu daftar yang bisa digulir diberi padding
 * supaya baris terakhirnya tidak tertutup.
 */
class FloatingTabBar(
    activity: Activity,
    private val bar: NavigationBarView?, // bar bawah (ponsel)
    private val rail: NavigationBarView?, // rail samping (TV / landscape)
    private val source: BackdropSource?,
) {
    private val watched = WeakHashMap<View, Int>() // view -> padding / margin bawah asli
    private val barBackground: Drawable? = bar?.background
    private val railBackground: Drawable? = rail?.background
    private val resources = activity.resources
    private var destination = 0
    private var insetBottom = 0
    private var hidden = false

    private val sheen = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 5000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            Glass.phase = it.animatedValue as Float
            if (bar?.isShown == true) bar.invalidate()
        }
    }

    init {
        current = this
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = updateSheen()
            override fun onStop(owner: LifecycleOwner) = sheen.cancel()
        })
        bar?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { _, insets ->
                insetBottom = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                ).bottom
                layoutBar()
                updateContent()
                WindowInsetsCompat.CONSUMED
            }
        }
    }

    private val floating get() = Glass.flag("tabbar_floating", true)
    private fun dp(value: Int) = (value * Glass.density).toInt()

    /** Baca pengaturan lalu terapkan; dipanggil saat mulai dan setelah pengaturan diubah. */
    fun apply() {
        bar?.let { decorateBar(it) }
        rail?.let { decorateRail(it) }
        show()
        layoutBar()
        updateContent()
        updateSheen()
    }

    fun onDestination(id: Int) {
        destination = id
        show()
        updateContent()
        bar?.post { watched.keys.toList().forEach(::adjust) }
    }

    @SuppressLint("ClickableViewAccessibility") // hanya membaca posisi sentuh
    private fun decorateBar(bar: NavigationBarView) {
        val style = Glass.style(GlassPart.TAB_BAR)
        bar.backgroundTintList = null
        if (style.enabled || floating) {
            val glass = GlassDrawable(GlassPart.TAB_BAR, topOnly = !floating)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && source != null) {
                glass.backdrop = Backdrop(source, bar)
            }
            bar.background = glass
        } else {
            bar.background = barBackground
        }
        bar.outlineProvider = ViewOutlineProvider.BACKGROUND
        bar.elevation = if (floating) dp(14) * style.amount(GlassParam.SHADOW) + dp(1) else dp(8).toFloat()

        for (index in 0 until bar.menu.size()) {
            val item = bar.findViewById<View>(bar.menu.getItem(index).itemId) ?: continue
            item.stateListAnimator = if (GlassStyler.pressEnabled()) GlassStyler.pressAnimator() else null
            // kilau mengikuti sentuhan
            item.setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN && bar.width > 0 &&
                    Glass.richMotion() && Glass.flag("glass_interactive", true)
                ) {
                    Glass.shift = ((view.left + event.x) / bar.width).coerceIn(0f, 1f)
                    bar.invalidate()
                }
                false
            }
        }
    }

    private fun decorateRail(rail: NavigationBarView) {
        if (floating && Glass.style(GlassPart.NAV_BAR).enabled) {
            // digambar menjorok ke dalam, jadi tampak melayang tanpa mengubah tata letak / fokus TV
            rail.background = InsetDrawable(GlassDrawable(GlassPart.NAV_BAR), dp(6))
        } else {
            rail.background = railBackground
        }
    }

    private fun layoutBar() {
        val bar = bar ?: return
        val params = bar.layoutParams as? ConstraintLayout.LayoutParams ?: return
        if (floating) {
            params.width = 0
            params.matchConstraintDefaultWidth = ConstraintLayout.LayoutParams.MATCH_CONSTRAINT_PERCENT
            params.matchConstraintPercentWidth = Glass.number("tabbar_width", 92).coerceIn(50, 100) / 100f
            params.horizontalBias = when (Glass.text("tabbar_align", "center")) {
                "start" -> 0.03f
                "end" -> 0.97f
                else -> 0.5f
            }
            params.height = dp(Glass.number("tabbar_height", 64).coerceIn(56, 88))
            params.bottomMargin = insetBottom + dp(Glass.number("tabbar_gap", 12).coerceIn(0, 48))
            val spacing = dp(Glass.number("tabbar_spacing", 4).coerceIn(0, 40))
            bar.updatePadding(left = spacing, right = spacing, top = 0, bottom = 0)
        } else {
            params.matchConstraintDefaultWidth = ConstraintLayout.LayoutParams.MATCH_CONSTRAINT_SPREAD
            params.horizontalBias = 0.5f
            params.height = resources.getDimensionPixelSize(R.dimen.nav_view_height) + insetBottom
            params.bottomMargin = 0
            bar.updatePadding(left = 0, right = 0, top = 0, bottom = insetBottom)
        }
        bar.layoutParams = params
    }

    /** Layar yang isinya boleh lewat di bawah bar. Layar lain (pemutar, dsb.) tetap di atasnya. */
    private fun extends() = floating && bar?.visibility == View.VISIBLE && destination in listOf(
        R.id.navigation_home, R.id.navigation_search, R.id.navigation_library,
        R.id.navigation_downloads, R.id.navigation_settings, R.id.navigation_settings_player,
        R.id.navigation_settings_updates, R.id.navigation_settings_ui,
        R.id.navigation_settings_account, R.id.navigation_settings_providers,
        R.id.navigation_settings_general,
    )

    private fun updateContent() {
        val source = source ?: return
        val params = source.layoutParams as? ConstraintLayout.LayoutParams ?: return
        val extend = extends()
        // Navigasi 3 tombol tinggi: isi berhenti di atasnya. Gestur: isi sampai tepi bawah.
        params.bottomMargin = if (extend && insetBottom > dp(32)) insetBottom else 0
        if (extend) {
            params.bottomToTop = ConstraintLayout.LayoutParams.UNSET
            params.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
        } else {
            params.bottomToBottom = ConstraintLayout.LayoutParams.UNSET
            params.bottomToTop = R.id.cast_mini_controller_holder
        }
        source.layoutParams = params
        source.capture = extend && Glass.style(GlassPart.TAB_BAR).enabled &&
                Glass.quality != GlassQuality.PERFORMANCE
    }

    /** Daftar yang bisa digulir (dan tombol melayang) yang mungkin tertutup bar. */
    fun watch(view: View) {
        if (watched.containsKey(view)) return
        watched[view] = if (isButton(view)) {
            (view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        } else {
            view.paddingBottom
        }
        view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.post { adjust(v) } }
        when (view) {
            is RecyclerView -> view.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = onScroll(recyclerView, dy)
            })

            is ScrollView, is NestedScrollView -> {
                var last = 0
                val listener = ViewTreeObserver.OnScrollChangedListener {
                    val dy = view.scrollY - last
                    last = view.scrollY
                    onScroll(view, dy)
                }
                // dilepas saat view hilang, supaya view lama tidak tertahan di memori
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnScrollChangedListener(listener)
                    override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnScrollChangedListener(listener)
                })
                if (view.isAttachedToWindow) view.viewTreeObserver.addOnScrollChangedListener(listener)
            }
        }
    }

    private fun isButton(view: View) =
        view is FloatingActionButton || view is ExtendedFloatingActionButton

    private fun adjust(view: View) {
        val original = watched[view] ?: return
        val bar = bar ?: return
        // view di dalam dialog punya jendela sendiri, jadi tidak tertutup bar
        if (!view.isAttachedToWindow || view.rootView !== bar.rootView) return
        var overlap = 0
        val button = isButton(view)
        val tall = button || view.height > view.rootView.height / 2
        val vertical = view !is RecyclerView || view.layoutManager?.canScrollVertically() == true
        if (extends() && tall && vertical) {
            val location = IntArray(2)
            view.getLocationInWindow(location)
            var bottom = location[1] + view.height
            if (button) {
                // posisi seandainya margin tambahan belum dipasang
                bottom += ((view.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin - original)
            }
            val params = bar.layoutParams as ViewGroup.MarginLayoutParams
            val barTop = bar.rootView.height - params.bottomMargin - params.height
            overlap = (bottom - barTop).coerceAtLeast(0)
        }
        val wanted = original + overlap
        if (button) {
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (params.bottomMargin != wanted) {
                params.bottomMargin = wanted
                view.layoutParams = params
            }
        } else if (view.paddingBottom != wanted) {
            if (overlap > 0) (view as? ViewGroup)?.clipToPadding = false
            view.updatePadding(bottom = wanted)
        }
    }

    private fun onScroll(view: View, dy: Int) {
        if (dy == 0 || bar == null || view.rootView !== bar.rootView) return
        // parallax: kilau bergeser mengikuti gulir
        if (Glass.richMotion() && Glass.flag("glass_parallax", true) && bar.isShown) {
            Glass.shift = (Glass.shift + dy / (view.height.coerceAtLeast(1) * 2f)).mod(1f)
            bar.invalidate()
        }
        if (!floating || !Glass.flag("tabbar_autohide", false)) return
        if (dy > 8 && !hidden) slide(true) else if (dy < -8 && hidden) slide(false)
    }

    private fun slide(hide: Boolean) {
        val bar = bar ?: return
        hidden = hide
        val margin = (bar.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        val animate = Glass.flag("tabbar_animation", true)
        bar.animate()
            .translationY(if (hide) (bar.height + margin).toFloat() else 0f)
            .setDuration(if (animate) Glass.duration() else 0)
            .setInterpolator(Glass.interpolator())
            .start()
    }

    private fun show() {
        hidden = false
        bar?.animate()?.cancel()
        bar?.translationY = 0f
    }

    private fun updateSheen() {
        val wanted = Glass.richMotion() && Glass.flag("glass_movement", false) &&
                Glass.style(GlassPart.TAB_BAR).enabled
        if (wanted && !sheen.isStarted) sheen.start()
        if (!wanted) sheen.cancel()
    }

    companion object {
        private var reference = WeakReference<FloatingTabBar>(null)
        var current: FloatingTabBar?
            get() = reference.get()
            private set(value) {
                reference = WeakReference(value)
            }
    }
}
