package com.lagradost.cloudstream4

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.lagradost.cloudstream4.compose.LocalFocusOutlineDefault
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DesktopRepositoryManager
import com.lagradost.cloudstream4.data.DesktopStorage
import com.lagradost.cloudstream4.data.DirectStreamStore
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.data.WindowStateData
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.app_name
import com.lagradost.cloudstream4.generated.resources.default_icon
import com.lagradost.cloudstream4.providers.DesktopProviderRegistry
import com.lagradost.cloudstream4.theme.CloudStreamTheme
import com.lagradost.cloudstream4.ui.CloudStreamDesktopApp
import com.lagradost.cloudstream4.ui.DesktopThemeUtils
import com.lagradost.cloudstream4.viewmodels.ExtensionsViewModel2
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Dimension

fun main() {
    val appSettings = AppSettings()
    val desktopPrefs = DesktopPreferences()
    val savedWindow = if (desktopPrefs.rememberWindowBounds.get()) {
        DesktopStorage.readJson(DesktopPaths.windowStateFile, WindowStateData())
    } else {
        WindowStateData()
    }

    val libraryStore = LibraryStore()
    val downloadManager = DesktopDownloadManager(appSettings)
    val streamStore = DirectStreamStore()
    val registry = DesktopProviderRegistry()
    val repoManager = DesktopRepositoryManager(
        settings = appSettings,
        onProvidersChanged = { registry.refresh() },
    )
    val extensionsViewModel = ExtensionsViewModel2(
        settings = appSettings,
        manager = repoManager,
    )

    application {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { repoManager.loadAllJvmPlugins() }
            }
        }
        setSingletonImageLoaderFactory { context ->
            ImageLoader.Builder(context)
                .components { add(KtorNetworkFetcherFactory()) }
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(context, 0.25)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(DesktopPaths.imageCacheDir)
                        .maxSizeBytes(256L * 1024 * 1024)
                        .build()
                }
                .crossfade(true)
                .build()
        }

        val initialPosition = if (savedWindow.posX != null && savedWindow.posY != null) {
            WindowPosition.Absolute(savedWindow.posX.dp, savedWindow.posY.dp)
        } else {
            WindowPosition.Aligned(androidx.compose.ui.Alignment.Center)
        }
        val windowState = rememberWindowState(
            size = DpSize(
                savedWindow.widthDp.coerceAtLeast(900f).dp,
                savedWindow.heightDp.coerceAtLeast(600f).dp,
            ),
            position = initialPosition,
            placement = if (savedWindow.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        )

        var themeMode by remember {
            val saved = if (appSettings.ui.theme.isSet()) {
                DesktopThemeUtils.parseThemeMode(appSettings.ui.theme.get())
            } else {
                com.lagradost.cloudstream4.theme.CloudStreamThemeMode.Dark
            }
            mutableStateOf(saved)
        }
        var primaryColor by remember {
            mutableStateOf(DesktopThemeUtils.parsePrimaryColor(appSettings.ui.primaryColor.get()))
        }

        fun persistWindowBounds() {
            if (!desktopPrefs.rememberWindowBounds.get()) return
            runCatching {
                val data = WindowStateData(
                    widthDp = windowState.size.width.value,
                    heightDp = windowState.size.height.value,
                    posX = (windowState.position as? WindowPosition.Absolute)?.x?.value,
                    posY = (windowState.position as? WindowPosition.Absolute)?.y?.value,
                    maximized = windowState.placement == WindowPlacement.Maximized,
                )
                DesktopStorage.writeJsonAtomic(DesktopPaths.windowStateFile, data)
            }
        }

        Window(
            onCloseRequest = {
                persistWindowBounds()
                exitApplication()
            },
            state = windowState,
            title = stringResource(Res.string.app_name),
            icon = painterResource(Res.drawable.default_icon),
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(900, 600)
            }

            CloudStreamTheme(mode = themeMode, primaryColor = primaryColor) {
                CompositionLocalProvider(LocalFocusOutlineDefault provides false) {
                    CloudStreamDesktopApp(
                        settings = appSettings,
                        desktopPrefs = desktopPrefs,
                        registry = registry,
                        libraryStore = libraryStore,
                        downloadManager = downloadManager,
                        streamStore = streamStore,
                        repoManager = repoManager,
                        extensionsViewModel = extensionsViewModel,
                        themeMode = themeMode,
                        primaryColor = primaryColor,
                        onThemeModeChange = { themeMode = it },
                        onPrimaryColorChange = { primaryColor = it },
                    )
                }
            }
        }
    }
}