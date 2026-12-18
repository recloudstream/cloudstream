package com.lagradost.cloudstream3.ui.settings.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout

/** Called inside a Compose dialog's content, not from the activity's composition. */
@Composable
fun SettingsDialogBlur() {
    val view = LocalView.current
    val phone = isLayout(PHONE) && !isLayout(TV or EMULATOR)
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (phone && window != null) {
            com.lagradost.cloudstream4.compose.PhoneDialogBlur.apply(window, view.context)
        }
    }
}
