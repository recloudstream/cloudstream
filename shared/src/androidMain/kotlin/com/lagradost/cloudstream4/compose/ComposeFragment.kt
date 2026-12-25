package com.lagradost.cloudstream4.compose

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.poster
import com.lagradost.cloudstream4.generated.resources.poster_horizontal
import com.lagradost.cloudstream4.generated.resources.star_filled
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
    val layoutFlag = DeviceLayout.layoutToFlag(LocalContext.current, layout)

    /**
     * Because these settings are rarely changes,
     * we do this here to prevent each and every poster from collecting this state
     * */
    val posterShowDub by settings.ui.posterShowDub.collectAsState()
    val posterShowHd by settings.ui.posterShowHd.collectAsState()
    val posterShowSub by settings.ui.posterShowSub.collectAsState()
    val posterShowTitle by settings.ui.posterShowTitle.collectAsState()
    val posterShowEpisode by settings.ui.posterShowEpisode.collectAsState()
    val posterSize by settings.ui.posterSize.collectAsState()
    val posterShowRating by settings.ui.posterShowRating.collectAsState()
    val bottomTitle by settings.ui.bottomTitle.collectAsState()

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
            LocalItemConfiguration provides ItemConfiguration(
                dub = posterShowDub,
                hd = posterShowHd,
                sub = posterShowSub,
                title = posterShowTitle,
                episode = posterShowEpisode,
                posterSize = posterSize,
                rating = posterShowRating,
                bottomTitle = bottomTitle,
                star = rememberVectorAsBitmap(Res.drawable.star_filled, TINY_SIZE, TINY_SIZE),
                verticalFallbackPoster = rememberVectorAsBitmap(
                    Res.drawable.poster,
                    VERTICAL_POSTER_WIDTH,
                    VERTICAL_POSTER_WIDTH / VERTICAL_ASPECT_RATIO
                ),
                horizontalFallbackPoster = rememberVectorAsBitmap(
                    Res.drawable.poster_horizontal,
                    HORIZONTAL_POSTER_WIDTH,
                    HORIZONTAL_POSTER_WIDTH / HORIZONTAL_ASPECT_RATIO
                )
            )
        ) {
            content()
        }
    }
}