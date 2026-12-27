package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.DesktopPlayerKind
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.data.DesktopBackup
import com.lagradost.cloudstream4.data.DesktopRepositoryManager
import com.lagradost.cloudstream4.data.DesktopStorage
import com.lagradost.cloudstream4.data.DirectStreamStore
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_folder_open
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_downloads
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_extensions
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_settings_outline
import com.lagradost.cloudstream4.desktop.generated.resources.ic_open_in_new
import com.lagradost.cloudstream4.desktop.generated.resources.ic_play
import com.lagradost.cloudstream4.player.ExternalPlayerLauncher
import com.lagradost.cloudstream4.theme.CloudStreamPrimaryColor
import com.lagradost.cloudstream4.theme.CloudStreamThemeMode
import com.mihon.presentation.settings.widget.EditTextPreferenceWidget
import com.mihon.presentation.settings.widget.ListPreferenceWidget
import com.mihon.presentation.settings.widget.PreferenceGroupHeader
import com.mihon.presentation.settings.widget.SwitchPreferenceWidget
import com.mihon.presentation.settings.widget.TextPreferenceWidget
import org.jetbrains.compose.resources.painterResource

@Composable
fun SettingsScreen(
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    libraryStore: LibraryStore,
    repoManager: DesktopRepositoryManager,
    streamStore: DirectStreamStore,
    currentThemeMode: CloudStreamThemeMode,
    currentPrimaryColor: CloudStreamPrimaryColor,
    onThemeModeChange: (CloudStreamThemeMode) -> Unit,
    onPrimaryColorChange: (CloudStreamPrimaryColor) -> Unit,
    onNotify: (String) -> Unit,
) {
    var detectedPlayersText by remember {
        mutableStateOf(
            ExternalPlayerLauncher.detectInstalledPlayers()
                .joinToString(", ") { it.displayName }
                .ifBlank { "None detected (install MPV or VLC for best playback)" }
        )
    }
    var playerKind by remember { mutableStateOf(desktopPrefs.resolvedPlayerKind()) }
    var customPlayerPath by remember { mutableStateOf(desktopPrefs.customPlayerPath.get()) }
    var customPlayerArgs by remember { mutableStateOf(desktopPrefs.customPlayerArgs.get()) }
    var preferFullscreen by remember { mutableStateOf(desktopPrefs.preferFullscreen.get()) }
    var showHeroBanner by remember { mutableStateOf(desktopPrefs.showHeroBanner.get()) }
    var showTitle by remember { mutableStateOf(settings.ui.posterShowTitle.get()) }
    var showRating by remember { mutableStateOf(settings.ui.posterShowRating.get()) }
    var rememberWindow by remember { mutableStateOf(desktopPrefs.rememberWindowBounds.get()) }
    var downloadPath by remember { mutableStateOf(DesktopPaths.resolveDownloadsDir(settings.general.downloadPath.get()).absolutePath) }
    var parallelDownloads by remember { mutableStateOf(settings.general.parallelDownloads.get().coerceIn(1, 6)) }
    var jsdelivrProxy by remember { mutableStateOf(settings.general.jsdelivrProxy.get()) }
    var autoUpdatePlugins by remember { mutableStateOf(settings.plugins.autoUpdate.get()) }
    var posterSize by remember { mutableStateOf(desktopPrefs.gridPosterSizeDp.get()) }

    val playerEntries = remember {
        DesktopPlayerKind.entries.associateWith { it.displayName }
    }
    val parallelEntries = remember {
        (1..6).associateWith { "$it concurrent download(s)" }
    }
    val posterSizeEntries = remember {
        linkedMapOf(140 to "Compact (140dp)", 168 to "Normal (168dp)", 200 to "Large (200dp)", 230 to "Extra Large (230dp)")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Settings",
            subtitle = "Customize appearance, video player, downloads, and extensions",
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item { PreferenceGroupHeader("Appearance") }
            item {
                ListPreferenceWidget(
                    value = currentThemeMode.name,
                    title = "Theme Mode",
                    subtitle = DesktopThemeUtils.themeModeEntries[currentThemeMode.name] ?: currentThemeMode.name,
                    icon = null,
                    entries = DesktopThemeUtils.themeModeEntries,
                    onValueChange = { name ->
                        settings.ui.theme.set(name)
                        onThemeModeChange(DesktopThemeUtils.parseThemeMode(name))
                    },
                )
            }
            item {
                val colorKey = settings.ui.primaryColor.get().ifBlank { "Normal" }
                ListPreferenceWidget(
                    value = colorKey,
                    title = "Accent Color",
                    subtitle = DesktopThemeUtils.primaryColorEntries[colorKey] ?: currentPrimaryColor.name,
                    icon = null,
                    entries = DesktopThemeUtils.primaryColorEntries,
                    onValueChange = { key ->
                        settings.ui.primaryColor.set(key)
                        onPrimaryColorChange(DesktopThemeUtils.parsePrimaryColor(key))
                    },
                )
            }
            item {
                ListPreferenceWidget(
                    value = posterSize,
                    title = "Poster Card Size",
                    subtitle = posterSizeEntries[posterSize] ?: "${posterSize}dp",
                    icon = null,
                    entries = posterSizeEntries,
                    onValueChange = {
                        posterSize = it
                        desktopPrefs.gridPosterSizeDp.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Show Featured Hero Banner",
                    subtitle = "Display the highlighted title card at the top of Home",
                    checked = showHeroBanner,
                    onCheckedChanged = {
                        showHeroBanner = it
                        desktopPrefs.showHeroBanner.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Show Poster Titles",
                    subtitle = "Display title labels below poster cards",
                    checked = showTitle,
                    onCheckedChanged = {
                        showTitle = it
                        settings.ui.posterShowTitle.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Show Poster Ratings",
                    subtitle = "Show score badge in the corner of poster cards",
                    checked = showRating,
                    onCheckedChanged = {
                        showRating = it
                        settings.ui.posterShowRating.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Remember Window Size & Position",
                    subtitle = "Restore window layout on startup",
                    checked = rememberWindow,
                    onCheckedChanged = {
                        rememberWindow = it
                        desktopPrefs.rememberWindowBounds.set(it)
                    },
                )
            }

            item { PreferenceGroupHeader("Playback (External Player)") }
            item {
                TextPreferenceWidget(
                    title = "Detected Players",
                    subtitle = "$detectedPlayersText. Click to re-scan.",
                    icon = painterResource(Res.drawable.ic_play),
                    onPreferenceClick = {
                        val found = ExternalPlayerLauncher.detectInstalledPlayers()
                        detectedPlayersText = found.joinToString(", ") { it.displayName }
                            .ifBlank { "None detected (install MPV or VLC for best playback)" }
                        onNotify("Detected ${found.size} player(s)")
                    },
                )
            }
            item {
                ListPreferenceWidget(
                    value = playerKind,
                    title = "Preferred Video Player",
                    subtitle = playerKind.displayName,
                    icon = painterResource(Res.drawable.ic_play),
                    entries = playerEntries,
                    onValueChange = {
                        playerKind = it
                        desktopPrefs.playerKind.set(it.name)
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Custom Player Executable",
                    subtitle = customPlayerPath.ifBlank { "Click to browse for mpv.exe / vlc.exe / custom player" },
                    icon = painterResource(Res.drawable.ic_folder_open),
                    onPreferenceClick = {
                        val picked = DesktopPaths.pickFile(
                            title = "Select Video Player Executable",
                            extensions = if (DesktopPaths.isWindows) listOf("exe", "bat", "cmd") else emptyList(),
                            description = "Executables",
                        )
                        if (picked != null) {
                            customPlayerPath = picked.absolutePath
                            desktopPrefs.customPlayerPath.set(picked.absolutePath)
                            playerKind = DesktopPlayerKind.Custom
                            desktopPrefs.playerKind.set(DesktopPlayerKind.Custom.name)
                            onNotify("Selected ${picked.name}")
                        }
                    },
                )
            }
            item {
                EditTextPreferenceWidget(
                    title = "Custom Player Arguments",
                    subtitle = "Template: %s  (placeholders: {url}, {title}, {referer}, {user_agent}, {sub}, {start})",
                    icon = null,
                    value = customPlayerArgs,
                    onConfirm = { newVal ->
                        customPlayerArgs = newVal
                        desktopPrefs.customPlayerArgs.set(newVal)
                        true
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Launch in Fullscreen",
                    subtitle = "Pass fullscreen flag when starting external players",
                    checked = preferFullscreen,
                    onCheckedChanged = {
                        preferFullscreen = it
                        desktopPrefs.preferFullscreen.set(it)
                    },
                )
            }

            item { PreferenceGroupHeader("Downloads") }
            item {
                TextPreferenceWidget(
                    title = "Download Folder",
                    subtitle = downloadPath,
                    icon = painterResource(Res.drawable.ic_nav_downloads),
                    onPreferenceClick = {
                        val picked = DesktopPaths.pickFolder("Select Downloads Folder")
                        if (picked != null) {
                            downloadPath = picked.absolutePath
                            settings.general.downloadPath.set(picked.absolutePath)
                            onNotify("Downloads folder updated")
                        }
                    },
                )
            }
            item {
                ListPreferenceWidget(
                    value = parallelDownloads,
                    title = "Parallel Downloads",
                    subtitle = parallelEntries[parallelDownloads] ?: "$parallelDownloads",
                    icon = null,
                    entries = parallelEntries,
                    onValueChange = {
                        parallelDownloads = it
                        settings.general.parallelDownloads.set(it)
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Open Downloads Folder",
                    subtitle = "Reveal saved videos in your file manager",
                    icon = painterResource(Res.drawable.ic_folder_open),
                    onPreferenceClick = {
                        DesktopPaths.revealInFileManager(DesktopPaths.resolveDownloadsDir(downloadPath))
                    },
                )
            }

            item { PreferenceGroupHeader("Extensions & Network") }
            item {
                SwitchPreferenceWidget(
                    title = "Use jsDelivr Proxy for GitHub",
                    subtitle = "Rewrite raw.githubusercontent.com plugin/repo URLs via cdn.jsdelivr.net",
                    checked = jsdelivrProxy,
                    onCheckedChanged = {
                        jsdelivrProxy = it
                        settings.general.jsdelivrProxy.set(it)
                    },
                )
            }
            item {
                SwitchPreferenceWidget(
                    title = "Auto-update Plugins",
                    subtitle = "Automatically check for plugin updates when initializing repositories",
                    checked = autoUpdatePlugins,
                    onCheckedChanged = {
                        autoUpdatePlugins = it
                        settings.plugins.autoUpdate.set(it)
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Open Plugins Folder",
                    subtitle = DesktopPaths.pluginsDir.absolutePath,
                    icon = painterResource(Res.drawable.ic_nav_extensions),
                    onPreferenceClick = { DesktopPaths.revealInFileManager(DesktopPaths.pluginsDir) },
                )
            }

            item { PreferenceGroupHeader("Data & Backup") }
            item {
                TextPreferenceWidget(
                    title = "Export Full Backup (JSON)",
                    subtitle = "Save library, watch history, repositories, playlists, and preferences",
                    icon = painterResource(Res.drawable.ic_folder_open),
                    onPreferenceClick = {
                        val dest = DesktopPaths.pickSaveFile(
                            title = "Export CloudStream Backup",
                            suggestedName = "cloudstream-desktop-backup.json",
                            extension = "json",
                        )
                        if (dest != null) {
                            runCatching {
                                val backup = DesktopBackup(
                                    library = libraryStore.snapshot.value,
                                    repositories = repoManager.savedRepositories.value,
                                    playlists = streamStore.playlists.value,
                                    preferences = desktopPrefs.exportAll(),
                                )
                                DesktopStorage.writeJsonAtomic(dest, backup)
                            }.onSuccess {
                                onNotify("Exported backup to ${dest.name}")
                            }.onFailure {
                                onNotify("Export failed: ${it.message}")
                            }
                        }
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Import Backup (JSON)",
                    subtitle = "Restore library, history, repositories, and playlists from a backup file",
                    icon = painterResource(Res.drawable.ic_folder_open),
                    onPreferenceClick = {
                        val src = DesktopPaths.pickFile(
                            title = "Import CloudStream Backup",
                            extensions = listOf("json"),
                            description = "JSON Backup",
                        )
                        if (src != null) {
                            runCatching {
                                val backup = DesktopStorage.json.decodeFromString<DesktopBackup>(src.readText(Charsets.UTF_8))
                                libraryStore.replaceSnapshot(backup.library)
                                repoManager.replaceRepositories(backup.repositories)
                                streamStore.replaceAll(backup.playlists)
                                desktopPrefs.importAll(backup.preferences)
                            }.onSuccess {
                                onNotify("Restored backup from ${src.name}")
                            }.onFailure {
                                onNotify("Import failed: ${it.message}")
                            }
                        }
                    },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Open App Data Folder",
                    subtitle = DesktopPaths.configDir.absolutePath,
                    icon = painterResource(Res.drawable.ic_nav_settings_outline),
                    onPreferenceClick = { DesktopPaths.revealInFileManager(DesktopPaths.configDir) },
                )
            }
            item {
                TextPreferenceWidget(
                    title = "Clear Image Cache",
                    subtitle = DesktopPaths.imageCacheDir.absolutePath,
                    icon = null,
                    onPreferenceClick = {
                        runCatching {
                            DesktopPaths.imageCacheDir.deleteRecursively()
                            DesktopPaths.imageCacheDir.mkdirs()
                        }
                        onNotify("Cleared image cache")
                    },
                )
            }

            item { PreferenceGroupHeader("About") }
            item {
                TextPreferenceWidget(
                    title = "CloudStream Desktop",
                    subtitle = "Version 4.9.1, ${System.getProperty("os.name")} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}",
                    icon = painterResource(Res.drawable.ic_open_in_new),
                    onPreferenceClick = {
                        DesktopPaths.openUrl("https://github.com/recloudstream/cloudstream")
                    },
                )
            }
        }
    }
}
