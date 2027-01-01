package com.lagradost.cloudstream4.theme

import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lagradost.cloudstream4.compose.HORIZONTAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.HORIZONTAL_POSTER_WIDTH
import com.lagradost.cloudstream4.compose.ItemConfiguration
import com.lagradost.cloudstream4.compose.LocalItemConfiguration
import com.lagradost.cloudstream4.compose.VERTICAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.VERTICAL_POSTER_WIDTH
import com.lagradost.cloudstream4.compose.rememberVectorAsBitmap
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.poster
import com.lagradost.cloudstream4.generated.resources.poster_horizontal
import com.lagradost.cloudstream4.generated.resources.star_filled
import com.mihon.presentation.LocalBackPress

enum class CloudStreamThemeMode {
    /** "Black" standard dark, #111111 backgrounds */
    Dark,

    /** "Amoled" / "AmoledLight" pure black (#000000) */
    Amoled,

    /** "AmoledLight" pure black (#000000) */
    AmoledLight,

    /** "Light" white/gray backgrounds, dark text */
    Light,

    /** "Dracula" */
    Dracula,

    /** "Lavender" */
    Lavender,

    /** "SilentBlue" */
    SilentBlue,

    /** "System" resolved on each platform via [isSystemInDarkTheme] */
    FollowSystem,

    /**
     * Uses platform dynamic color system, Material You on Android 12+,
     * falls back to [Dark] on unsupported platforms.
     */
    Dynamic,
}

expect fun perfToMode(
    perf: String?
): CloudStreamThemeMode

expect fun perfToColor(
    perf: String?
): CloudStreamPrimaryColor

@Composable
fun modeToTheme(
    mode: CloudStreamThemeMode,
    primaryColor: CloudStreamPrimaryColor
): CloudStreamColorScheme {
    val dynamicTheme = DeviceTheme.resolveDynamicTheme()
    val dynamicPrimary = DeviceTheme.resolveDynamicPrimaryColor()
    val dynamicSecondary = DeviceTheme.resolveDynamicSecondaryColor()
    val systemDark = isSystemInDarkTheme()
    val color =
        remember(mode, primaryColor, systemDark, dynamicTheme, dynamicPrimary, dynamicSecondary) {
            val base = when (mode) {
                CloudStreamThemeMode.Dark -> darkScheme()
                CloudStreamThemeMode.Amoled -> amoledScheme()
                CloudStreamThemeMode.AmoledLight -> amoledLightScheme()
                CloudStreamThemeMode.Light -> lightScheme()
                CloudStreamThemeMode.Dracula -> draculaScheme()
                CloudStreamThemeMode.Lavender -> lavenderScheme()
                CloudStreamThemeMode.SilentBlue -> silentBlueScheme()
                CloudStreamThemeMode.FollowSystem -> if (systemDark) darkScheme() else lightScheme()
                CloudStreamThemeMode.Dynamic -> dynamicTheme
            }
            when {
                mode == CloudStreamThemeMode.Dynamic -> base
                primaryColor == CloudStreamPrimaryColor.DYNAMIC -> base.copy(primary = dynamicPrimary)
                primaryColor == CloudStreamPrimaryColor.DYNAMIC_TWO -> base.copy(primary = dynamicSecondary)
                else -> base.copy(primary = primaryColor.color)
            }
        }
    return color
}

private fun CloudStreamColorScheme.toMaterial3ColorScheme() = if (isLight) {
    lightColorScheme(
        primary = primary,
        background = background,
        surface = surface,
        surfaceVariant = surfaceVariant,
        surfaceContainer = surfaceContainer,
        onBackground = onBackground,
        onSurface = onBackground,
        onSurfaceVariant = onSurfaceVariant,
        onPrimary = Color.White,
    )
} else {
    darkColorScheme(
        primary = primary,
        background = background,
        surface = surface,
        surfaceVariant = surfaceVariant,
        surfaceContainer = surfaceContainer,
        onBackground = onBackground,
        onSurface = onBackground,
        onSurfaceVariant = onSurfaceVariant,
        onPrimary = Color.White,
    )
}

internal val LocalSharedInfiniteTransition =
    staticCompositionLocalOf<InfiniteTransition> { throw NotImplementedError() }

/**
 * Global synchronized animation, so many items in e.g. a LazyList can animate at the same time,
 * even if they appeared at different times
 * */
@Composable
@ReadOnlyComposable
fun MaterialTheme.infiniteSharedTransition() = LocalSharedInfiniteTransition.current

@Composable
fun CloudStreamPreviewTheme(content: @Composable () -> Unit) {
    val verticalPosterWidth = VERTICAL_POSTER_WIDTH
    val verticalPosterHeight = verticalPosterWidth / VERTICAL_ASPECT_RATIO
    val horizontalPosterWidth = HORIZONTAL_POSTER_WIDTH
    val horizontalPosterHeight = horizontalPosterWidth / HORIZONTAL_ASPECT_RATIO
    CompositionLocalProvider(
        LocalBackPress provides { },
        LocalItemConfiguration provides ItemConfiguration(
            dub = true,
            hd = true,
            sub = true,
            title = true,
            episode = true,
            posterSize = 0,
            rating = true,
            bottomTitle = true,
            star = rememberVectorAsBitmap(Res.drawable.star_filled),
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
        CloudStreamTheme(content = content)
    }
}

@Composable
fun CloudStreamTheme(
    mode: CloudStreamThemeMode = CloudStreamThemeMode.FollowSystem,
    primaryColor: CloudStreamPrimaryColor = CloudStreamPrimaryColor.NORMAL,
    content: @Composable () -> Unit,
) {
    val csColors = modeToTheme(mode, primaryColor)
    val globalTransition = rememberInfiniteTransition(label = "GlobalSharedTransition")
    // We do not provide csColors as a global, because people should use MaterialTheme directly instead
    CompositionLocalProvider(LocalSharedInfiniteTransition provides globalTransition) {
        MaterialTheme(
            colorScheme = csColors.toMaterial3ColorScheme(),
            content = content,
            typography = AppFont.typography
        )
    }
}