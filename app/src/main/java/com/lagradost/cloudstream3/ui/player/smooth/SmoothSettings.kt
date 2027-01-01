package com.lagradost.cloudstream3.ui.player.smooth

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R

/** Pengaturan yang dipakai renderer. */
data class SmoothConfig(
    val targetFps: Int = 60,      // 0 = ikuti layar
    val maxSide: Int = 1280,      // sisi terpanjang video saat diproses
    val quality: Int = 1,         // 0 ringan, 1 seimbang, 2 teliti
    val strength: Float = 1f,     // intensitas gerak 0..1
    val compare: Boolean = false, // kiri asli, kanan halus
    val offsetMs: Int = 0,        // koreksi sinkron; positif = video ditunda
    val adaptive: Boolean = true,
)

/** Angka per detik dari renderer. */
data class SmoothStats(
    val sourceFps: Int,
    val shownFps: Int,
    val targetFps: Int,
    val skipped: Int,
    val renderMs: Float,
    val lagMs: Float,
    val width: Int,
    val height: Int,
    val passthrough: Boolean,
)

object SmoothSettings {
    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(context.getString(R.string.smooth_motion_key), false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit {
            putBoolean(context.getString(R.string.smooth_motion_key), enabled)
        }
    }

    fun load(context: Context): SmoothConfig {
        val prefs = prefs(context)
        fun number(key: Int, default: Int) =
            prefs.getString(context.getString(key), null)?.toIntOrNull() ?: default

        val mode = prefs.getString(context.getString(R.string.smooth_motion_mode_key), "auto")
        val (side, quality) = when (mode) {
            "performance" -> 960 to 0
            "balanced" -> 1280 to 1
            "quality" -> 1920 to 2
            "custom" -> number(R.string.smooth_motion_quality_key, 1280) to
                    number(R.string.smooth_motion_level_key, 1)

            else -> 1280 to 1
        }
        return SmoothConfig(
            targetFps = number(R.string.smooth_motion_fps_key, 60),
            maxSide = side,
            quality = quality,
            strength = prefs.getInt(
                context.getString(R.string.smooth_motion_strength_key), 100
            ) / 100f,
            compare = prefs.getBoolean(context.getString(R.string.smooth_motion_compare_key), false),
            offsetMs = prefs.getInt(context.getString(R.string.smooth_motion_offset_key), 0),
            adaptive = mode == null || mode == "auto",
        )
    }

    /** Engine butuh OpenGL ES 3.1 (compute shader) dan library Rust. */
    fun isSupported(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val glVersion = manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        return glVersion >= 0x30001 && SmoothNative.available
    }
}
