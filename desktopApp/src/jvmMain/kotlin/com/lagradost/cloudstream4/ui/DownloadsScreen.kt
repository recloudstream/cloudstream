package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DownloadStatus
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_delete
import com.lagradost.cloudstream4.desktop.generated.resources.ic_folder_open
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_downloads
import com.lagradost.cloudstream4.desktop.generated.resources.ic_play
import com.lagradost.cloudstream4.desktop.generated.resources.ic_replay
import java.io.File

@Composable
fun DownloadsScreen(
    downloadManager: DesktopDownloadManager,
    settings: AppSettings,
    onNotify: (String) -> Unit,
) {
    val tasks by downloadManager.tasks.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    val downloadDir = remember(settings.general.downloadPath.get()) {
        DesktopPaths.resolveDownloadsDir(settings.general.downloadPath.get())
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Downloads",
            subtitle = "Saving to ${downloadDir.absolutePath}",
            actions = {
                BlackButton(
                    text = "Open Folder",
                    onClick = { DesktopPaths.revealInFileManager(downloadDir) },
                )
                if (tasks.any { it.status == DownloadStatus.Completed }) {
                    BlackButton(
                        text = "Clear Done",
                        onClick = { downloadManager.clearCompleted() },
                    )
                }
                if (tasks.isNotEmpty()) {
                    WhiteButton(
                        text = "New Download",
                        onClick = { showAddDialog = true },
                    )
                }
            },
        )

        if (tasks.isEmpty()) {
            EmptyStateView(
                icon = Res.drawable.ic_nav_downloads,
                title = "No downloads yet",
                description = "Add a direct MP4/MKV or HLS (.m3u8) stream URL to download for offline playback.",
                actionLabel = "New Download",
                onAction = { showAddDialog = true },
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(tasks, key = { it.id }) { task ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = File(task.outputPath).name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                StatusPill(
                                    text = task.status.name,
                                    containerColor = when (task.status) {
                                        DownloadStatus.Completed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                        DownloadStatus.Failed -> MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    contentColor = when (task.status) {
                                        DownloadStatus.Completed -> MaterialTheme.colorScheme.primary
                                        DownloadStatus.Failed -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onBackground
                                    },
                                )
                            }

                            if (task.status == DownloadStatus.Downloading || task.status == DownloadStatus.Queued) {
                                val progress = when {
                                    task.isHls && task.totalSegments != null && task.totalSegments > 0 ->
                                        task.completedSegments.toFloat() / task.totalSegments.toFloat()
                                    task.totalBytes != null && task.totalBytes > 0 ->
                                        (task.bytesDownloaded.toFloat() / task.totalBytes.toFloat()).coerceIn(0f, 1f)
                                    else -> null
                                }
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                val stats = buildString {
                                    append(DesktopDownloadManager.formatBytes(task.bytesDownloaded))
                                    if (task.totalBytes != null && task.totalBytes > 0) {
                                        append(" / ${DesktopDownloadManager.formatBytes(task.totalBytes)}")
                                    }
                                    if (task.isHls && task.totalSegments != null) {
                                        append("   ${task.completedSegments}/${task.totalSegments} segments")
                                    }
                                    if (task.status == DownloadStatus.Downloading && task.speedBytesPerSec > 0) {
                                        append("   ${DesktopDownloadManager.formatSpeed(task.speedBytesPerSec)}")
                                    }
                                    if (!task.errorMessage.isNullOrBlank()) {
                                        append("   ${task.errorMessage}")
                                    }
                                }
                                Text(
                                    text = stats,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = DesktopTokens.TabularNumerals,
                                    ),
                                    color = if (task.status == DownloadStatus.Failed) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    when (task.status) {
                                        DownloadStatus.Downloading, DownloadStatus.Queued -> {
                                            BlackButton(
                                                text = "Cancel",
                                                onClick = { downloadManager.cancel(task.id) },
                                            )
                                        }
                                        DownloadStatus.Completed -> {
                                            SmallIconActionButton(
                                                icon = Res.drawable.ic_play,
                                                contentDescription = "Open file",
                                                onClick = {
                                                    if (!DesktopPaths.openFile(File(task.outputPath))) {
                                                        onNotify("Could not open downloaded file")
                                                    }
                                                },
                                            )
                                            SmallIconActionButton(
                                                icon = Res.drawable.ic_folder_open,
                                                contentDescription = "Show in folder",
                                                onClick = { DesktopPaths.revealInFileManager(File(task.outputPath)) },
                                            )
                                        }
                                        DownloadStatus.Failed, DownloadStatus.Cancelled -> {
                                            SmallIconActionButton(
                                                icon = Res.drawable.ic_replay,
                                                contentDescription = "Retry",
                                                onClick = { downloadManager.retry(task.id) },
                                            )
                                        }
                                    }
                                    SmallIconActionButton(
                                        icon = Res.drawable.ic_delete,
                                        contentDescription = "Remove",
                                        onClick = { downloadManager.remove(task.id, deleteFile = false) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var referer by remember { mutableStateOf("") }

        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { showAddDialog = false },
            title = { Text("New Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BlackTextField(
                        value = title,
                        placeHolder = "File title (e.g. Big Buck Bunny)",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { title = it },
                    )
                    BlackTextField(
                        value = url,
                        placeHolder = "https://example.com/video.mp4 or .m3u8",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { url = it },
                    )
                    BlackTextField(
                        value = referer,
                        placeHolder = "Referer header (optional)",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { referer = it },
                    )
                }
            },
            confirmButton = {
                WhiteButton(
                    text = "Start Download",
                    onClick = {
                        if (url.isNotBlank()) {
                            val headers = if (referer.isNotBlank()) mapOf("Referer" to referer.trim()) else emptyMap()
                            downloadManager.enqueue(
                                title = title.trim().ifBlank { url.substringAfterLast('/').substringBefore('?').ifBlank { "download" } },
                                url = url.trim(),
                                headers = headers,
                            )
                            showAddDialog = false
                            onNotify("Download queued")
                        }
                    },
                )
            },
            dismissButton = {
                BlackButton(text = "Cancel", onClick = { showAddDialog = false })
            },
        )
    }
}
