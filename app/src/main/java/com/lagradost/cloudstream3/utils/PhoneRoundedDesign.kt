package com.lagradost.cloudstream3.utils

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.chip.Chip
import com.google.android.material.button.MaterialButton
import com.lagradost.cloudstream3.R
import com.google.android.material.button.MaterialButtonToggleGroup
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import kotlin.math.roundToInt

/** Apply the phone Downloads-style pill shape to actions in a specific custom surface. */
object PhoneRoundedDesign {
    private fun isPhone() = isLayout(PHONE) && !isLayout(TV or EMULATOR)

    fun applyChipOutline(chip: Chip) {
        if (!isPhone()) return
        chip.chipStrokeColor = AppCompatResources.getColorStateList(chip.context, R.color.phone_rounded_chip_outline)
        chip.chipStrokeWidth = chip.resources.displayMetrics.density
    }

    fun applyRoundedChip(chip: Chip) {
        if (!isPhone()) return
        chip.shapeAppearanceModel = chip.shapeAppearanceModel.toBuilder()
            .setAllCornerSizes(30f * chip.resources.displayMetrics.density).build()
        applyChipOutline(chip)
    }

    fun applyDialogWindow(dialog: Dialog) {
        if (isPhone()) dialog.window?.setBackgroundDrawableResource(R.drawable.home_rounded_section)
    }

    fun applyFields(root: View) {
        if (!isPhone()) return
        fun visit(view: View) {
            if (view is EditText) {
                val left = view.paddingLeft
                val top = view.paddingTop
                val right = view.paddingRight
                val bottom = view.paddingBottom
                view.setBackgroundResource(R.drawable.home_rounded_section)
                view.setPadding(left, top, right, bottom)
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        visit(root)
    }

    /** Style only the existing retry/browser error actions; callbacks are unchanged. */
    fun applyErrorActions(root: View, secondary: MaterialButton) {
        if (!isPhone()) return
        applyActions(root)
        secondary.strokeWidth = secondary.resources.displayMetrics.density.roundToInt().coerceAtLeast(1)
        secondary.strokeColor = android.content.res.ColorStateList.valueOf(
            com.google.android.material.color.MaterialColors.getColor(secondary, R.attr.roundedSurfaceOutline)
        )
    }

    fun applyActions(root: View) {
        if (!isPhone()) return
        val radius = (30f * root.resources.displayMetrics.density).roundToInt()
        fun visit(view: View) {
            if (view is MaterialButton && view.parent !is MaterialButtonToggleGroup) {
                view.cornerRadius = radius
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        visit(root)
    }
}
