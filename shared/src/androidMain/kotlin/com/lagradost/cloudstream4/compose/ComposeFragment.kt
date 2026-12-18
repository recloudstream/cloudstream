package com.lagradost.cloudstream4.compose

import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.theme.CloudStreamTheme
import com.lagradost.cloudstream4.theme.perfToColor
import com.lagradost.cloudstream4.theme.perfToMode
import com.mihon.presentation.LocalBackPress
import com.mihon.presentation.settings.collectAsState

/** Backwards compatible fragment for compose, before we switch entirely to compose navigation */
fun Screen.createComposeView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?,
): View = ComposeView(inflater.context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
        CloudStreamThemeAppSettings(this@createComposeView::Content)
    }
}

@Composable
fun CloudStreamThemeAppSettings(content: @Composable () -> Unit) {
    val settings = rememberAppSettings()
    val mode by settings.ui.theme.collectAsState()
    val primaryColor by settings.ui.primaryColor.collectAsState()
    val layout by settings.ui.layout.collectAsState()
    val context = LocalContext.current
    val layoutFlag = DeviceLayout.layoutToFlag(context, layout)
    // The shared module cannot reference the app module's theme attributes directly.
    fun themeColor(name: String): Color? {
        val attr = context.resources.getIdentifier(name, "attr", context.packageName)
        if (attr == 0) return null
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attr, value, true)) return null
        return if (value.resourceId != 0) {
            runCatching { Color(context.getColor(value.resourceId)) }.getOrNull()
        } else if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
            Color(value.data)
        } else null
    }

    CloudStreamTheme(
        mode = perfToMode(mode),
        primaryColor = perfToColor(primaryColor),
    ) {
        val backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current) {
            "No OnBackPressedDispatcherOwner was provided via LocalOnBackPressedDispatcherOwner"
        }.onBackPressedDispatcher

        CompositionLocalProvider(
            LocalBackPress provides backDispatcher::onBackPressed,
            DeviceLayout.LocalLayout provides layoutFlag,
            LocalPhoneRoundedDesign provides (layoutFlag and PHONE),
            LocalSettingsDialogWindow provides {
                val view = LocalView.current
                SideEffect {
                    val window = (view.parent as? DialogWindowProvider)?.window
                    if ((layoutFlag and PHONE) && window != null) {
                        PhoneDialogBlur.apply(window, view.context)
                    }
                }
            },
            LocalPhoneCardColor provides themeColor("iconGrayBackground"),
            LocalPhoneCardStrokeColor provides themeColor("roundedSurfaceOutline")
        ) {
            content()
        }
    }
}