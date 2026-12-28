package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.WhiteFilterChip
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DirectStreamStore
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_copy
import com.lagradost.cloudstream4.desktop.generated.resources.ic_delete
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_downloads
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_streams
import com.lagradost.cloudstream4.desktop.generated.resources.ic_refresh
import com.lagradost.cloudstream4.desktop.generated.resources.ic_tv
import com.lagradost.cloudstream4.player.ExternalPlayerLauncher
import com.lagradost.cloudstream4.player.PlaybackRequest
import com.lagradost.cloudstream4.setPlainText
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
fun StreamsScreen(
    streamStore: DirectStreamStore,
    downloadManager: DesktopDownloadManager,
    desktopPrefs: DesktopPreferences,
    onNotify: (String) -> Unit,
) {
    val playlists by streamStore.playlists.collectAsState()
    var selectedPlaylistId by remember(playlists) { mutableStateOf(playlists.firstOrNull()?.id) }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var channelQuery by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var showQuickPlayDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current

    val activePlaylist = remember(playlists, selectedPlaylistId) {
        playlists.firstOrNull { it.id == selectedPlaylistId } ?: playlists.firstOrNull()
    }
    val groups = remember(activePlaylist) {
        activePlaylist?.channels?.map { it.group }?.distinct()?.sorted().orEmpty()
    }
    val visibleChannels = remember(activePlaylist, selectedGroup, channelQuery) {
        activePlaylist?.channels.orEmpty().filter { ch ->
            (selectedGroup == null || ch.group == selectedGroup) &&
                (channelQuery.isBlank() || ch.name.contains(channelQuery, ignoreCase = true) || ch.group.contains(channelQuery, ignoreCase = true))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Streams & IPTV",
            subtitle = "Play direct URLs or manage M3U / M3U8 playlists",
            actions = {
                BlackButton(
                    text = "Play URL",
                    onClick = { showQuickPlayDialog = true },
                )
                BlackButton(
                    text = "Import File",
                    onClick = {
                        val file = DesktopPaths.pickFile(
                            title = "Import M3U Playlist",
                            extensions = listOf("m3u", "m3u8"),
                            description = "M3U Playlists",
                        )
                        if (file != null) {
                            scope.launch {
                                streamStore.importFromFile(file.nameWithoutExtension, file)
                                    .onSuccess {
                                        selectedPlaylistId = it.id
                                        onNotify("Imported ${it.channels.size} channels from ${file.name}")
                                    }
                                    .onFailure { onNotify("Import failed: ${it.message}") }
                            }
                        }
                    },
                )
                if (playlists.isNotEmpty()) {
                    WhiteButton(
                        text = "Add Playlist URL",
                        onClick = { showImportDialog = true },
                    )
                }
            },
        )

        if (playlists.isEmpty()) {
            EmptyStateView(
                icon = Res.drawable.ic_nav_streams,
                title = "No playlists yet",
                description = "Import an M3U/M3U8 playlist file or URL, or use \"Play URL\" to launch any stream in MPV or VLC.",
                actionLabel = "Add Playlist URL",
                onAction = { showImportDialog = true },
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(playlists, key = { it.id }) { pl ->
                    WhiteFilterChip(
                        selected = activePlaylist?.id == pl.id,
                        label = "${pl.name} (${pl.channels.size})",
                        onClick = {
                            selectedPlaylistId = pl.id
                            selectedGroup = null
                        },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BlackTextField(
                    value = channelQuery,
                    placeHolder = "Filter channels...",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    onValueChange = { channelQuery = it },
                )
                activePlaylist?.let { pl ->
                    SmallIconActionButton(
                        icon = Res.drawable.ic_refresh,
                        contentDescription = "Refresh playlist",
                        onClick = {
                            scope.launch {
                                streamStore.refreshPlaylist(pl.id)
                                    .onSuccess { onNotify("Refreshed ${it.name} (${it.channels.size} channels)") }
                                    .onFailure { onNotify("Refresh failed: ${it.message}") }
                            }
                        },
                    )
                    SmallIconActionButton(
                        icon = Res.drawable.ic_delete,
                        contentDescription = "Remove playlist",
                        onClick = {
                            streamStore.removePlaylist(pl.id)
                            onNotify("Removed ${pl.name}")
                        },
                    )
                }
            }

            if (groups.size > 1) {
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        WhiteFilterChip(
                            selected = selectedGroup == null,
                            label = "All Groups",
                            onClick = { selectedGroup = null },
                        )
                    }
                    items(groups, key = { it }) { group ->
                        WhiteFilterChip(
                            selected = selectedGroup == group,
                            label = group,
                            onClick = { selectedGroup = if (selectedGroup == group) null else group },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visibleChannels, key = { it.id }) { ch ->
                    val req = PlaybackRequest(
                        url = ch.url,
                        title = ch.name,
                        headers = ch.headers,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!ch.logoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ch.logoUrl,
                                        contentDescription = ch.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp),
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_tv),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ch.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = ch.group,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SmallIconActionButton(
                                icon = Res.drawable.ic_copy,
                                contentDescription = "Copy stream URL",
                                onClick = {
                                    scope.launch {
                                        clipboard.setPlainText(ch.name, ch.url)
                                        onNotify("Copied stream URL")
                                    }
                                },
                            )
                            SmallIconActionButton(
                                icon = Res.drawable.ic_nav_downloads,
                                contentDescription = "Download stream",
                                onClick = {
                                    downloadManager.enqueue(ch.name, ch.url, ch.headers)
                                    onNotify("Queued download for ${ch.name}")
                                },
                            )
                            WhiteButton(
                                text = "Play",
                                onClick = {
                                    ExternalPlayerLauncher.launch(req, desktopPrefs)
                                        .onSuccess { onNotify(it) }
                                        .onFailure { onNotify("Playback error: ${it.message}") }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQuickPlayDialog) {
        PlayStreamDialog(
            initialTitle = "Direct Stream",
            onDismiss = { showQuickPlayDialog = false },
            onPlay = { req ->
                ExternalPlayerLauncher.launch(req, desktopPrefs)
                    .onSuccess { onNotify(it) }
                    .onFailure { onNotify("Playback error: ${it.message}") }
            },
            onDownload = { title, url, headers ->
                downloadManager.enqueue(title, url, headers)
                onNotify("Queued download for $title")
            },
        )
    }

    if (showImportDialog) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }

        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { if (!loading) showImportDialog = false },
            title = { Text("Import M3U Playlist URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BlackTextField(
                        value = name,
                        placeHolder = "Playlist name (optional)",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { name = it },
                    )
                    BlackTextField(
                        value = url,
                        placeHolder = "https://example.com/playlist.m3u8",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { url = it },
                    )
                }
            },
            confirmButton = {
                WhiteButton(
                    text = if (loading) "Importing..." else "Import",
                    onClick = {
                        if (!loading && url.isNotBlank()) {
                            loading = true
                            scope.launch {
                                streamStore.importFromUrl(name, url)
                                    .onSuccess {
                                        selectedPlaylistId = it.id
                                        showImportDialog = false
                                        onNotify("Imported ${it.channels.size} channels")
                                    }
                                    .onFailure {
                                        onNotify("Import failed: ${it.message}")
                                    }
                                loading = false
                            }
                        }
                    },
                )
            },
            dismissButton = {
                BlackButton(text = "Cancel", onClick = { if (!loading) showImportDialog = false })
            },
        )
    }
}
