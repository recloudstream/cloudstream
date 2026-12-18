package com.lagradost.cloudstream3.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build.VERSION.SDK_INT
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout

private const val PACKAGE_NAME = BuildConfig.APPLICATION_ID
private const val TAG = "PowerManagerAPI"

object BatteryOptimizationChecker {

    fun isAppRestricted(context: Context?): Boolean {
        if (SDK_INT >= 23 && context != null) {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return !powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }

        return false // below Marshmallow, it's always unrestricted when app is in background
    }

    fun openBatteryOptimizationSettings(context: Context) {
        if (shouldShowBatteryOptimizationDialog(context)) {
            context.showBatteryOptimizationDialog()
        }
    }

    fun Context.showBatteryOptimizationDialog() {
        val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
        try {
            val dialog = AlertDialog.Builder(this, R.style.AlertDialogCustom)
                .setTitle(R.string.battery_dialog_title)
                .setIcon(R.drawable.ic_battery)
                .setMessage(R.string.battery_dialog_message)
                .setPositiveButton(R.string.ok) { _, _ -> showRequestIgnoreBatteryOptDialog() }
                .setNegativeButton(R.string.cancel) { _, _ ->
                    settingsManager.edit {
                        putBoolean(getString(R.string.battery_optimisation_key), false)
                    }
                }
                .create()
            dialog.show()
            if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
                val density = resources.displayMetrics.density
                val popupWidth = (resources.displayMetrics.widthPixels - 32f * density).toInt().coerceAtLeast(1)
                dialog.window?.apply {
                    clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    setBackgroundDrawableResource(R.drawable.phone_search_provider_dialog_background)
                    setLayout(popupWidth, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
                }
                dialog.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.apply {
                    textSize = 20f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                dialog.findViewById<android.widget.TextView>(android.R.id.message)?.textSize = 16f
                listOf(
                    android.content.DialogInterface.BUTTON_POSITIVE to true,
                    android.content.DialogInterface.BUTTON_NEGATIVE to false
                ).forEach { (which, primary) ->
                    val button = dialog.getButton(which)
                    val bg = com.google.android.material.color.MaterialColors.getColor(
                        button, if (primary) R.attr.textColor else R.attr.iconGrayBackground
                    )
                    val fg = com.google.android.material.color.MaterialColors.getColor(
                        button, if (primary) R.attr.iconGrayBackground else R.attr.textColor
                    )
                    val height = (40f * density).toInt()
                    val shape = android.graphics.drawable.GradientDrawable().apply {
                        setColor(bg)
                        cornerRadius = 30f * density
                        if (!primary) setStroke(
                            density.toInt().coerceAtLeast(1),
                            com.google.android.material.color.MaterialColors.getColor(button, R.attr.roundedSurfaceOutline)
                        )
                    }
                    button.backgroundTintList = null
                    button.background = android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(fg and 0x00ffffff or 0x33000000), shape, null
                    )
                    button.setTextColor(fg)
                    button.setTextSize(15f)
                    button.setPadding(button.paddingLeft, 0, button.paddingRight, 0)
                    button.minHeight = height
                    button.minimumHeight = height
                    button.layoutParams = button.layoutParams.apply { this.height = height }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error showing battery optimization dialog", t)
        }
    }

    private fun shouldShowBatteryOptimizationDialog(context: Context): Boolean {
        val isRestricted = isAppRestricted(context)
        val isOptimizedNotShown = PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(context.getString(R.string.battery_optimisation_key), true)
        return isRestricted && isOptimizedNotShown && isLayout(PHONE)
    }

    fun Context.showRequestIgnoreBatteryOptDialog() {
        try {
            val intent = Intent().apply {
                action =  Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                data = "package:$PACKAGE_NAME".toUri()
            }
            startActivity(intent)
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to invoke APP_DETAILS intent", t)
            if (t is ActivityNotFoundException) {
                showToast("Exception: Activity Not Found")
            } else {
                showToast(R.string.app_info_intent_error)
            }
        }
    }
}
