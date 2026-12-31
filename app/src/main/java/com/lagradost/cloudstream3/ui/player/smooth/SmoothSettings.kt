package com.lagradost.cloudstream3.ui.player.smooth

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R

object SmoothSettings {
    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(context.getString(R.string.smooth_motion_key), false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit {
            putBoolean(context.getString(R.string.smooth_motion_key), enabled)
        }
    }

    fun targetFps(context: Context): Int = intPref(context, R.string.smooth_motion_fps_key, 60)

    /** Sisi terpanjang video saat diproses; makin kecil makin ringan. */
    fun maxSide(context: Context): Int = intPref(context, R.string.smooth_motion_quality_key, 1280)

    private fun intPref(context: Context, key: Int, default: Int): Int =
        prefs(context).getString(context.getString(key), null)?.toIntOrNull() ?: default

    /** Engine butuh OpenGL ES 3.1 (compute shader) dan library Rust. */
    fun isSupported(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val glVersion = manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        return glVersion >= 0x30001 && SmoothNative.available
    }
}
