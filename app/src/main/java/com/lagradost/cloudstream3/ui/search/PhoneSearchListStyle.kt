package com.lagradost.cloudstream3.ui.search

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import kotlin.math.roundToInt

/** Phone-only spacing and bounded shapes; does not change search actions. */
internal object PhoneSearchListStyle {
    private fun enabled() = isLayout(PHONE) && !isLayout(TV or EMULATOR)

    fun row(view: View) {
        if (!enabled()) return
        val density = view.resources.displayMetrics.density
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
            params.marginStart = (16 * density).roundToInt()
            params.marginEnd = (16 * density).roundToInt()
            view.layoutParams = params
        }
        view.clipToOutline = true
    }

    fun footer(button: MaterialButton) {
        if (!enabled()) return
        row(button)
        val density = button.resources.displayMetrics.density
        button.cornerRadius = (30 * density).roundToInt()
        button.strokeWidth = density.roundToInt().coerceAtLeast(1)
        button.strokeColor = ColorStateList.valueOf(
            MaterialColors.getColor(button, R.attr.roundedSurfaceOutline)
        )
    }
}
