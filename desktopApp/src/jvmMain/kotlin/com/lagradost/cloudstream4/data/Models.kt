package com.lagradost.cloudstream4.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class WatchStatus(val label: String) {
    Watching("Watching"),
    PlanToWatch("Plan to Watch"),
    Completed("Completed"),
    OnHold("On Hold"),
    Dropped("Dropped"),
}

@Serializable
data class LibraryItem(
    val id: String,
    val title: String,
    val url: String,
    val apiName: String,
    val type: String,
    val posterUrl: String? = null,
    val year: Int? = null,
    val score: Double? = null,
    val status: WatchStatus = WatchStatus.PlanToWatch,
    val isFavorite: Boolean = false,
    val watchedEpisodes: Set<String> = emptySet(),
    val totalEpisodes: Int? = null,
    val addedAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class WatchHistoryEntry(
    val itemId: String,
    val title: String,
    val url: String,
    val apiName: String,
    val type: String,
    val posterUrl: String? = null,
    val episodeKey: String? = null,
    val episodeLabel: String? = null,
    val streamUrl: String? = null,
    val positionSeconds: Long = 0L,
    val durationSeconds: Long = 0L,
    val watchedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class LibrarySnapshot(
    val items: List<LibraryItem> = emptyList(),
    val history: List<WatchHistoryEntry> = emptyList(),
    val searchHistory: List<String> = emptyList(),
)

@Serializable
data class SavedRepository(
    val name: String,
    val url: String,
    val iconUrl: String? = null,
    val description: String? = null,
    val addedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class RepoManifestJson(
    @SerialName("iconUrl") val iconUrl: String? = null,
    @SerialName("name") val name: String? = "Unnamed Repository",
    @SerialName("description") val description: String? = null,
    @SerialName("manifestVersion") val manifestVersion: Int? = 1,
    @SerialName("pluginLists") val pluginLists: List<String>? = emptyList(),
)

@Serializable
data class SitePluginJson(
    @SerialName("url") val url: String? = null,
    @SerialName("status") val status: Int? = 1,
    @SerialName("version") val version: Int? = 1,
    @SerialName("apiVersion") val apiVersion: Int? = 1,
    @SerialName("name") val name: String? = null,
    @SerialName("internalName") val internalName: String? = null,
    @SerialName("authors") val authors: List<String>? = emptyList(),
    @SerialName("description") val description: String? = null,
    @SerialName("repositoryUrl") val repositoryUrl: String? = null,
    @SerialName("tvTypes") val tvTypes: List<String>? = null,
    @SerialName("language") val language: String? = null,
    @SerialName("iconUrl") val iconUrl: String? = null,
    @SerialName("fileSize") val fileSize: Long? = null,
    @SerialName("fileHash") val fileHash: String? = null,
    @SerialName("jarUrl") val jarUrl: String? = null,
    @SerialName("jarFileSize") val jarFileSize: Long? = null,
    @SerialName("jarHash") val jarHash: String? = null,
)

@Serializable
data class PluginManifestJson(
    @SerialName("name") val name: String? = null,
    @SerialName("pluginClassName") val pluginClassName: String? = null,
    @SerialName("requiresResources") val requiresResources: Boolean? = false,
    @SerialName("version") val version: Int? = null,
)

enum class PluginCompatibility {
    JvmCompatible,
    AndroidDexOnly,
    InvalidArchive,
}

data class PluginArchiveInfo(
    val filePath: String,
    val compatibility: PluginCompatibility,
    val manifest: PluginManifestJson?,
    val classEntryCount: Int,
    val dexEntryCount: Int,
    val errorMessage: String? = null,
)

@Serializable
enum class DownloadStatus {
    Queued,
    Downloading,
    Completed,
    Failed,
    Cancelled,
}

@Serializable
data class DownloadTask(
    val id: String,
    val title: String,
    val url: String,
    val outputPath: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val status: DownloadStatus = DownloadStatus.Queued,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long? = null,
    val speedBytesPerSec: Long = 0L,
    val completedSegments: Int = 0,
    val totalSegments: Int? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class M3uChannel(
    val id: String,
    val name: String,
    val url: String,
    val group: String = "Uncategorized",
    val logoUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class M3uPlaylist(
    val id: String,
    val name: String,
    val source: String,
    val channels: List<M3uChannel> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class WindowStateData(
    val widthDp: Float = 1280f,
    val heightDp: Float = 780f,
    val posX: Float? = null,
    val posY: Float? = null,
    val maximized: Boolean = false,
)

@Serializable
data class DesktopBackup(
    val version: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val library: LibrarySnapshot = LibrarySnapshot(),
    val repositories: List<SavedRepository> = emptyList(),
    val playlists: List<M3uPlaylist> = emptyList(),
    val preferences: Map<String, String> = emptyMap(),
)
