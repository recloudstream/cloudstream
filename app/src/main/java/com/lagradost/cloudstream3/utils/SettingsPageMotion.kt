package com.lagradost.cloudstream3.utils

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import androidx.navigation.NavOptions
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout

/** Motion for real Settings pages only; never applied to dialogs or TV. */
object SettingsPageMotion {
    private val settingsPages = setOf(
        R.id.navigation_settings, R.id.navigation_settings_general,
        R.id.navigation_settings_player, R.id.navigation_settings_ui,
        R.id.navigation_settings_providers, R.id.navigation_settings_updates,
        R.id.navigation_settings_account, R.id.navigation_settings_extensions,
        R.id.navigation_settings_plugins, R.id.navigation_test_providers,
        R.id.navigation_downloads, R.id.navigation_download_child, R.id.navigation_download_queue,
        R.id.navigation_subtitles, R.id.navigation_chrome_subtitles
    )

    fun isSettingsPage(destination: Int?): Boolean = destination != null && destination in settingsPages

    fun options(context: Context, from: Int?, destination: Int): NavOptions? {
        if (!isLayout(PHONE) || isLayout(TV or EMULATOR) || from == null || from !in settingsPages || destination !in settingsPages || from == destination) return null
        val enabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()
        val mode = if (enabled) PreferenceManager.getDefaultSharedPreferences(context)
            .getString("bottom_navigation_animation", "spring") else "off"
        val animations = when (mode) {
            "elastic" -> intArrayOf(R.anim.bottom_nav_elastic_enter_forward, R.anim.bottom_nav_elastic_exit_forward, R.anim.bottom_nav_elastic_enter_backward, R.anim.bottom_nav_elastic_exit_backward)
            "spring" -> intArrayOf(R.anim.bottom_nav_spring_enter_forward, R.anim.bottom_nav_spring_exit_forward, R.anim.bottom_nav_spring_enter_backward, R.anim.bottom_nav_spring_exit_backward)
            "soft" -> intArrayOf(R.anim.bottom_nav_soft_enter_forward, R.anim.bottom_nav_soft_exit_forward, R.anim.bottom_nav_soft_enter_backward, R.anim.bottom_nav_soft_exit_backward)
            "smooth" -> intArrayOf(R.anim.bottom_nav_smooth_enter_forward, R.anim.bottom_nav_smooth_exit_forward, R.anim.bottom_nav_smooth_enter_backward, R.anim.bottom_nav_smooth_exit_backward)
            else -> intArrayOf(0, 0, 0, 0)
        }
        return NavOptions.Builder()
            .setEnterAnim(animations[0]).setExitAnim(animations[1])
            .setPopEnterAnim(animations[2]).setPopExitAnim(animations[3]).build()
    }
}
