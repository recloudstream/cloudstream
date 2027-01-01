package com.lagradost.cloudstream3.ui.glass

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute

/**
 * Halaman pengaturan Liquid Glass (atau Floating Tab Bar) dengan pratinjau langsung.
 * Baris-barisnya dibuat dari kode karena berubah mengikuti komponen yang dipilih.
 */
fun showGlassSettings(activity: Activity, tabBarPage: Boolean) {
    GlassSettings(activity, tabBarPage).show()
}

private const val PRESETS_KEY = "glass_presets"

private class GlassSettings(private val activity: Activity, private val tabBarPage: Boolean) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
    private var scope = if (tabBarPage) GlassPart.TAB_BAR else GlassPart.GLOBAL
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val textColor = activity.colorFromAttribute(R.attr.textColor)

    private lateinit var source: BackdropSource
    private lateinit var panel: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var circle: TextView

    private fun dp(value: Int) = (value * Glass.density).toInt()
    private fun string(@StringRes id: Int) = activity.getString(id)
    private fun array(id: Int) = activity.resources.getStringArray(id).toList()

    fun show() {
        val dialog = Dialog(activity, R.style.AlertDialogCustomBlack)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(activity.colorFromAttribute(R.attr.primaryBlackBackground))
            fitsSystemWindows = true
        }
        val back = text("←  " + string(if (tabBarPage) R.string.floating_tab_bar else R.string.liquid_glass), 18f)
        back.isClickable = true
        back.isFocusable = true
        back.setBackgroundResource(outlineRipple())
        back.setOnClickListener { dialog.dismiss() }
        root.addView(back)
        root.addView(preview(), LinearLayout.LayoutParams(MATCH_PARENT, dp(200)))
        root.addView(
            ScrollView(activity).apply { addView(rows) },
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        )
        rebuild()
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            GlassStyler.style(activity.window.decorView)
            FloatingTabBar.current?.apply()
            activity.window.decorView.invalidate()
        }
        dialog.show()
        dialog.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    private fun outlineRipple(): Int {
        val value = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
        return value.resourceId
    }

    // ---- pratinjau ----

    private fun preview(): View {
        val frame = FrameLayout(activity)
        source = BackdropSource(activity).apply { capture = true }
        source.addView(PreviewArt(activity), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(source, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        panel = text("", 15f).apply { gravity = Gravity.CENTER }
        frame.addView(panel, FrameLayout.LayoutParams(dp(210), dp(86), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(20), dp(20), 0, 0)
        })
        circle = text("▶", 22f).apply { gravity = Gravity.CENTER }
        frame.addView(circle, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(30), dp(28), 0)
        })
        tabs = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            listOf("⌂", "⌕", "▤", "⇩", "⚙").forEach {
                addView(
                    text(it, 20f).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
                )
            }
        }
        frame.addView(tabs)
        return frame
    }

    private fun glass(view: View, part: GlassPart, oval: Boolean = false) {
        val drawable = GlassDrawable(part, oval = oval)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) drawable.backdrop = Backdrop(source, view)
        view.background = drawable
    }

    private fun refreshPreview() {
        panel.text = array(R.array.glass_parts)[scope.ordinal]
        glass(panel, scope)
        glass(circle, GlassPart.PLAYER, oval = true)
        glass(tabs, GlassPart.TAB_BAR)
        val frameWidth = activity.resources.displayMetrics.widthPixels
        val floating = prefs.getBoolean("tabbar_floating", true)
        val width = if (floating) frameWidth * prefs.getInt("tabbar_width", 92) / 100 else frameWidth
        val side = when (prefs.getString("tabbar_align", "center")) {
            "start" -> Gravity.START
            "end" -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        val height = dp(if (floating) prefs.getInt("tabbar_height", 64) else 64)
        tabs.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.BOTTOM or side).apply {
            bottomMargin = if (floating) dp(prefs.getInt("tabbar_gap", 12)) else 0
        }
        val spacing = dp(prefs.getInt("tabbar_spacing", 4))
        tabs.setPadding(spacing, 0, spacing, 0)
        source.invalidate()
        panel.invalidate()
        tabs.invalidate()
        circle.invalidate()
    }

    // ---- baris pengaturan ----

    private fun rebuild() {
        val focused = rows.indexOfChild(rows.focusedChild)
        rows.removeAllViews()
        if (tabBarPage) tabBarRows() else glassRows()
        if (focused >= 0) rows.getChildAt(focused)?.requestFocus()
        refreshPreview()
    }

    private fun tabBarRows() {
        toggle(R.string.tabbar_floating, "tabbar_floating", true)
        choice(R.string.tabbar_align, "tabbar_align", listOf("start", "center", "end"), array(R.array.tabbar_align_names), "center")
        slider(R.string.tabbar_width, "tabbar_width", 50, 100, 92)
        slider(R.string.tabbar_height, "tabbar_height", 56, 88, 64)
        slider(R.string.tabbar_gap, "tabbar_gap", 0, 48, 12)
        slider(R.string.tabbar_spacing, "tabbar_spacing", 0, 40, 4)
        toggle(R.string.tabbar_animation, "tabbar_animation", true)
        toggle(R.string.tabbar_autohide, "tabbar_autohide", false)
        header(R.string.liquid_glass)
        useGlobal()
        if (!prefs.getBoolean(glassKey(scope, "global"), true)) {
            listOf(GlassParam.OPACITY, GlassParam.BLUR, GlassParam.RADIUS, GlassParam.TINT, GlassParam.INTENSITY)
                .forEach(::param)
        }
        button(R.string.glass_reset_all) {
            removeKeys { it.startsWith("tabbar_") || it.startsWith("glass_tabbar_") }
        }
    }

    private fun glassRows() {
        val parts = array(R.array.glass_parts)
        pick(string(R.string.glass_component) + ": " + parts[scope.ordinal], parts, scope.ordinal) {
            scope = GlassPart.entries[it]
            rebuild()
        }
        val global = scope == GlassPart.GLOBAL
        if (!global) {
            useGlobal()
            if (prefs.getBoolean(glassKey(scope, "global"), true)) return
        }
        toggle(R.string.glass_enable, glassKey(scope, "enabled"), true)
        GlassParam.entries.filter { it != GlassParam.BLUR_STYLE }.forEach(::param)
        val styles = array(R.array.glass_blur_styles)
        val style = current(scope)
        pick(string(R.string.glass_blur_style) + ": " + styles[style[GlassParam.BLUR_STYLE]], styles, style[GlassParam.BLUR_STYLE]) {
            prefs.edit { putInt(glassKey(scope, GlassParam.BLUR_STYLE.key), it) }
            rebuild()
        }
        colorRows(style.color)

        if (!global) {
            button(R.string.glass_reset_component) {
                removeKeys { it.startsWith("glass_${scope.key}_") && !it.endsWith("_global") }
            }
            return
        }

        choice(R.string.glass_appearance, "glass_appearance", listOf("auto", "light", "dark"), array(R.array.glass_appearance_names), "auto")
        val qualities = array(R.array.glass_quality_names).toMutableList()
        qualities[0] = "${qualities[0]} (${qualities[1 + Glass.detectedQuality.ordinal]})"
        choice(R.string.glass_quality, "glass_quality", listOf("auto", "high", "balanced", "performance"), qualities, "auto")

        header(R.string.glass_animation)
        toggle(R.string.glass_anim_enable, "glass_anim", true)
        slider(R.string.glass_anim_speed, "glass_anim_speed", 50, 200, 100)
        slider(R.string.glass_anim_duration, "glass_anim_duration", 100, 600, 250)
        toggle(R.string.glass_spring, "glass_spring", true)
        toggle(R.string.glass_touch, "glass_touch", true)
        toggle(R.string.glass_interactive, "glass_interactive", true)
        toggle(R.string.glass_parallax, "glass_parallax", true)
        toggle(R.string.glass_movement, "glass_movement", false)

        header(R.string.glass_presets)
        presetRows()
        button(R.string.glass_reset_all) {
            removeKeys { it.startsWith("glass_") && it != PRESETS_KEY }
        }
    }

    private fun useGlobal() {
        val key = glassKey(scope, "global")
        toggle(R.string.glass_use_global, key, true) { useGlobal ->
            if (useGlobal) return@toggle
            // mulai dari tampilan global sekarang, bukan dari angka bawaan
            val current = current(GlassPart.GLOBAL)
            prefs.edit {
                GlassParam.entries.forEach {
                    if (!prefs.contains(glassKey(scope, it.key))) putInt(glassKey(scope, it.key), current[it])
                }
                if (!prefs.contains(glassKey(scope, "color"))) putInt(glassKey(scope, "color"), current.color)
            }
        }
    }

    /** Nilai tersimpan saat ini (bukan dari cache, yang dipakai untuk menggambar). */
    private fun current(part: GlassPart): GlassStyle {
        val all = prefs.all
        return resolveStyle(part) { all[it] }
    }

    private fun param(param: GlassParam) {
        slider(
            array(R.array.glass_params)[param.ordinal], glassKey(scope, param.key), 0, param.max,
            param.default
        )
    }

    private fun colorRows(color: Int) {
        val key = glassKey(scope, "color")
        switch(string(R.string.glass_dynamic_tint), color == 0) { dynamic ->
            prefs.edit { putInt(key, if (dynamic) 0 else Glass.accent) }
            rebuild()
        }
        if (color == 0) return
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        val swatch = View(activity)
        fun paintSwatch() {
            swatch.background = GradientDrawable().apply {
                setColor(ColorUtils.HSLToColor(hsl))
                cornerRadius = dp(8).toFloat()
            }
        }
        paintSwatch()
        rows.addView(swatch, LinearLayout.LayoutParams(MATCH_PARENT, dp(28)).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) })
        listOf(R.string.glass_hue to 360, R.string.glass_saturation to 100, R.string.glass_lightness to 100)
            .forEachIndexed { index, (label, max) ->
                val scale = if (index == 0) 1f else 100f
                bar(string(label), 0, max, (hsl[index] * scale).toInt(), null) {
                    hsl[index] = (it ?: 0) / scale
                    prefs.edit { putInt(key, ColorUtils.HSLToColor(hsl)) }
                    paintSwatch()
                    refreshPreview()
                }
            }
    }

    private fun presetRows() {
        val names = array(R.array.glass_preset_names)
        val line = LinearLayout(activity)
        GlassPreset.entries.forEach { preset ->
            line.addView(Button(activity).apply {
                text = names[preset.ordinal]
                isAllCaps = false
                setOnClickListener { write(presetEdits(preset.values)) }
            })
        }
        rows.addView(HorizontalScrollView(activity).apply { addView(line) })

        val json = prefs.getString(PRESETS_KEY, null)
        CustomPresets.names(json).forEach { name ->
            button("★ $name") {
                val actions = arrayOf(string(R.string.glass_apply), string(R.string.glass_rename), string(R.string.glass_delete))
                AlertDialog.Builder(activity, R.style.AlertDialogCustom)
                    .setTitle(name)
                    .setItems(actions) { _, which ->
                        when (which) {
                            0 -> write(CustomPresets.edits(json, name))
                            1 -> askName(name) { write(mapOf(PRESETS_KEY to CustomPresets.rename(json, name, it))) }
                            2 -> write(mapOf(PRESETS_KEY to CustomPresets.delete(json, name)))
                        }
                    }
                    .show()
            }
        }
        button(R.string.glass_save_preset) {
            askName("") {
                write(mapOf(PRESETS_KEY to CustomPresets.save(json, it, current(GlassPart.GLOBAL))))
            }
        }
    }

    private fun askName(current: String, done: (String) -> Unit) {
        val input = EditText(activity).apply {
            setText(current)
            setSingleLine()
            setHint(R.string.glass_preset_name)
        }
        AlertDialog.Builder(activity, R.style.AlertDialogCustom)
            .setTitle(R.string.glass_preset_name)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun write(edits: Map<String, Any>) {
        prefs.edit {
            edits.forEach { (key, value) ->
                when (value) {
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                }
            }
        }
        rebuild()
    }

    private fun removeKeys(matches: (String) -> Boolean) {
        val keys = prefs.all.keys.filter(matches)
        prefs.edit { keys.forEach { remove(it) } }
        rebuild()
    }

    // ---- komponen baris ----

    private fun text(value: CharSequence, size: Float): TextView = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(textColor)
        setPadding(dp(16), dp(8), dp(16), dp(8))
    }

    private fun header(@StringRes label: Int) {
        rows.addView(text(string(label), 16f).apply { setTextColor(Glass.accent) })
    }

    private fun toggle(@StringRes label: Int, key: String, default: Boolean, before: ((Boolean) -> Unit)? = null) {
        switch(string(label), prefs.getBoolean(key, default)) {
            before?.invoke(it)
            prefs.edit { putBoolean(key, it) }
            rebuild()
        }
    }

    private fun switch(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
        rows.addView(SwitchCompat(activity).apply {
            text = label
            setTextColor(textColor)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isChecked = checked
            setOnCheckedChangeListener { _, value -> changed(value) }
        })
    }

    private fun slider(@StringRes label: Int, key: String, min: Int, max: Int, default: Int) {
        slider(string(label), key, min, max, default)
    }

    private fun slider(label: String, key: String, min: Int, max: Int, default: Int) {
        bar(label, min, max, prefs.getInt(key, default), default) {
            if (it == null) prefs.edit { remove(key) } else prefs.edit { putInt(key, it) }
            refreshPreview()
        }
    }

    /** Label + slider + tombol ↺ (kalau ada nilai bawaan). [changed] menerima null saat direset. */
    private fun bar(label: String, min: Int, max: Int, value: Int, default: Int?, changed: (Int?) -> Unit) {
        val title = text("$label: $value", 14f)
        var resetting = false
        val seek = SeekBar(activity).apply {
            this.max = max - min
            progress = value - min
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    title.text = "$label: ${progress + min}"
                    if (fromUser && !resetting) changed(progress + min)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        val line = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(seek, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (default != null) {
            line.addView(text("↺", 18f).apply {
                isClickable = true
                isFocusable = true
                contentDescription = string(R.string.glass_reset)
                setBackgroundResource(outlineRipple())
                setOnClickListener {
                    resetting = true
                    seek.progress = default - min
                    resetting = false
                    changed(null)
                }
            })
        }
        rows.addView(title)
        rows.addView(line)
    }

    private fun choice(@StringRes label: Int, key: String, values: List<String>, names: List<String>, default: String) {
        val selected = values.indexOf(prefs.getString(key, default)).coerceAtLeast(0)
        pick(string(label) + ": " + names[selected], names.take(values.size), selected) {
            prefs.edit { putString(key, values[it]) }
            rebuild()
        }
    }

    private fun pick(title: String, names: List<String>, selected: Int, chosen: (Int) -> Unit) {
        button(title) {
            AlertDialog.Builder(activity, R.style.AlertDialogCustom)
                .setSingleChoiceItems(names.toTypedArray(), selected) { dialog, which ->
                    dialog.dismiss()
                    chosen(which)
                }
                .show()
        }
    }

    private fun button(@StringRes label: Int, run: () -> Unit) {
        button(string(label), run)
    }

    private fun button(label: String, run: () -> Unit) {
        rows.addView(Button(activity).apply {
            text = label
            isAllCaps = false
            setOnClickListener { run() }
        })
    }
}

/** Latar warna-warni supaya efek blur dan pembiasan terlihat di pratinjau. */
private class PreviewArt(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.shader = LinearGradient(0f, 0f, w, h, 0xFF1A237E.toInt(), 0xFF880E4F.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        val colors = intArrayOf(0xFFFFB300.toInt(), 0xFF00E5FF.toInt(), 0xFFFF5252.toInt(), 0xFF69F0AE.toInt())
        for (index in 0 until 10) {
            paint.color = colors[index % colors.size]
            canvas.drawCircle(w * ((index * 0.23f) % 1f), h * ((index * 0.37f + 0.2f) % 1f), h * 0.13f, paint)
        }
        paint.color = -1
        paint.textSize = h * 0.16f
        canvas.drawText("CloudStream · Liquid Glass", w * 0.04f, h * 0.62f, paint)
    }
}
