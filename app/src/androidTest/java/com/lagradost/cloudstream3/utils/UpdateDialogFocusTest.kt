package com.lagradost.cloudstream3.utils

import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.ui.settings.Globals.updateTv
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateDialogFocusTest {
    @Test
    fun updateDialogFocusesUpdateButtonOnTvLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val layoutKey = context.getString(R.string.app_layout_key)
        val hadLayoutPreference = preferences.contains(layoutKey)
        val previousLayout = preferences.getInt(layoutKey, -1)

        preferences.edit(commit = true) { putInt(layoutKey, 1) }
        context.updateTv()

        try {
            assertTrue(isLayout(TV))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val dialog = AlertDialog.Builder(activity, R.style.AlertDialogCustom)
                        .setPositiveButton(R.string.update, null)
                        .setNegativeButton(R.string.cancel, null)
                        .showWithUpdateDefaultFocus()

                    assertTrue(
                        dialog.getButton(DialogInterface.BUTTON_POSITIVE).hasFocus()
                    )
                    dialog.dismiss()
                }
            }
        } finally {
            preferences.edit(commit = true) {
                if (hadLayoutPreference) {
                    putInt(layoutKey, previousLayout)
                } else {
                    remove(layoutKey)
                }
            }
            context.updateTv()
        }
    }
}
