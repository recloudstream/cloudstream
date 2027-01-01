package com.lagradost.cloudstream4

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.lagradost.cloudstream4.compose.HORIZONTAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.HORIZONTAL_POSTER_WIDTH
import com.lagradost.cloudstream4.compose.ItemConfiguration
import com.lagradost.cloudstream4.compose.LocalFocusOutlineDefault
import com.lagradost.cloudstream4.compose.LocalItemConfiguration
import com.lagradost.cloudstream4.compose.TINY_SIZE
import com.lagradost.cloudstream4.compose.VERTICAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.VERTICAL_POSTER_WIDTH
import com.lagradost.cloudstream4.compose.rememberVectorAsBitmap
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.app_name
import com.lagradost.cloudstream4.generated.resources.default_icon
import com.lagradost.cloudstream4.generated.resources.poster
import com.lagradost.cloudstream4.generated.resources.poster_horizontal
import com.lagradost.cloudstream4.generated.resources.star_filled
import com.lagradost.cloudstream4.theme.CloudStreamTheme
import com.lagradost.cloudstream4.theme.perfToColor
import com.lagradost.cloudstream4.theme.perfToMode
import com.mihon.presentation.settings.collectAsState
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource


@Composable
fun CloudStreamThemeAppSettings(content: @Composable () -> Unit) {
    val settings = rememberAppSettings()
    val mode by settings.ui.theme.collectAsState()
    val primaryColor by settings.ui.primaryColor.collectAsState()
    val posterShowDub by settings.ui.posterShowDub.collectAsState()
    val posterShowHd by settings.ui.posterShowHd.collectAsState()
    val posterShowSub by settings.ui.posterShowSub.collectAsState()
    val posterShowTitle by settings.ui.posterShowTitle.collectAsState()
    val posterShowEpisode by settings.ui.posterShowEpisode.collectAsState()
    val posterSize by settings.ui.posterSize.collectAsState()
    val posterShowRating by settings.ui.posterShowRating.collectAsState()
    val bottomTitle by settings.ui.bottomTitle.collectAsState()

    val posterMultiplier = 1.0f + posterSize.toFloat() * 0.1f
    val verticalPosterWidth = VERTICAL_POSTER_WIDTH * posterMultiplier
    val verticalPosterHeight = verticalPosterWidth / VERTICAL_ASPECT_RATIO
    val horizontalPosterWidth = HORIZONTAL_POSTER_WIDTH * posterMultiplier
    val horizontalPosterHeight = horizontalPosterWidth / HORIZONTAL_ASPECT_RATIO

    CloudStreamTheme(
        mode = perfToMode(mode),
        primaryColor = perfToColor(primaryColor),
    ) {
        CompositionLocalProvider(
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
                    verticalPosterWidth,
                    verticalPosterHeight
                ),
                horizontalFallbackPoster = rememberVectorAsBitmap(
                    Res.drawable.poster_horizontal,
                    horizontalPosterWidth,
                    horizontalPosterHeight
                ),
                verticalPosterWidth = verticalPosterWidth,
                verticalPosterHeight = verticalPosterHeight,
                horizontalPosterWidth = horizontalPosterWidth,
                horizontalPosterHeight = horizontalPosterHeight,
            )
        ) {
            content()
        }
    }
}

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = stringResource(Res.string.app_name),
        icon = painterResource(Res.drawable.default_icon)
    ) {
        CloudStreamThemeAppSettings {
            CompositionLocalProvider(LocalFocusOutlineDefault provides false) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    HomeScreen.Content()
                    /*Column {
                        Text("Hello, World!")
                        Row {
                            WhiteButton("Hello in White") {
                            }
                            BlackButton("Hello in Black") {
                            }
                        }
                        var checked by remember { mutableStateOf(false) }
                        SwitchPreferenceWidget(
                            title = "hello", subtitle = "world", icon = painterResource(
                                Res.drawable.preview
                            ),
                            checked = checked,
                            onCheckedChanged = { checked = !checked }
                        )
                    }*/
                }
            }

        }
    }
}