package com.mihon.presentation.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import com.lagradost.cloudstream4.compose.LocalPhoneRoundedDesign
import com.lagradost.cloudstream4.compose.LocalSettingsDialogSurface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component1
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component2
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.mihon.material.AppBar
import com.mihon.material.Scaffold

@Composable
fun PreferenceScaffold(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    onBackPressed: (() -> Unit)? = null,
    itemsProvider: @Composable () -> List<Preference>,
) {
    val (top, bottom) = remember { FocusRequester.createRefs() }

    val dialogSurface = if (LocalPhoneRoundedDesign.current) MaterialTheme.colorScheme.background else null
    CompositionLocalProvider(LocalSettingsDialogSurface provides dialogSurface) {
        Scaffold(
            // TODO @WindowInsets remove this when we have converted everything to compose
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                AppBar(
                    modifier = Modifier.focusRequester(top).focusProperties {
                        down = bottom
                    },
                    title = title,
                    navigateUp = onBackPressed,
                    actions = actions,
                    scrollBehavior = it,
                )
            },
            content = { contentPadding ->
                PreferenceScreen(
                    modifier = Modifier.focusRequester(bottom).focusProperties {
                        up = top
                    },
                    items = itemsProvider(),
                    contentPadding = contentPadding,
                )
            },
        )
    }
}
