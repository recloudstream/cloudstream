package com.lagradost.cloudstream3.ui.setup

import android.content.res.ColorStateList
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import kotlin.math.roundToInt

/** Phone setup choices share the standard rounded, trailing-check row. */
internal fun setupChoiceLayout(multiple: Boolean): Int =
    if (isLayout(PHONE) && !isLayout(TV or EMULATOR)) {
        if (multiple) R.layout.search_provider_choice_phone else R.layout.setup_phone_single_choice
    } else if (multiple) R.layout.search_provider_choice else R.layout.setup_single_choice

/** Styles the existing setup actions without changing their order or callbacks. */
internal fun styleSetupButtonPair(previous: MaterialButton, next: MaterialButton) {
    if (!isLayout(PHONE) || isLayout(TV or EMULATOR)) return
    val density = previous.resources.displayMetrics.density
    val height = (52 * density).roundToInt()
    val halfGap = (4 * density).roundToInt()
    listOf(previous, next).forEach { button ->
        button.layoutParams = (button.layoutParams as LinearLayout.LayoutParams).apply {
            width = 0
            this.height = height
            weight = 1f
            marginStart = halfGap
            marginEnd = halfGap
        }
        button.cornerRadius = (30 * density).roundToInt()
        button.letterSpacing = 0.02f
    }
    previous.strokeWidth = density.roundToInt().coerceAtLeast(1)
    previous.strokeColor = ColorStateList.valueOf(
        MaterialColors.getColor(previous, R.attr.roundedSurfaceOutline)
    )
}
