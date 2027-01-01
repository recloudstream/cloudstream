package com.lagradost.cloudstream3.ui

import android.app.Dialog
import com.lagradost.cloudstream3.ui.glass.GlassPart
import com.lagradost.cloudstream3.ui.glass.glassWindow

/** Efek kaca pada dialog yang sudah ditampilkan; mengikuti pengaturan Liquid Glass. */
fun Dialog.applyGlass(part: GlassPart = GlassPart.DIALOG) = glassWindow(part)
