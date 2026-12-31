package com.lagradost.cloudstream3.ui

import android.app.Dialog
import android.os.Build
import android.view.WindowManager

/**
 * Efek "kaca" pada dialog: isi di belakangnya diburamkan dan dialog sedikit tembus.
 * Hanya Android 12+ dengan GPU yang mendukung blur antar-jendela; selain itu tidak berubah.
 */
fun Dialog.applyGlass() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = window ?: return
    if (!window.windowManager.isCrossWindowBlurEnabled) return
    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    window.attributes = window.attributes.apply {
        blurBehindRadius = 70
        alpha = 0.9f
    }
}
