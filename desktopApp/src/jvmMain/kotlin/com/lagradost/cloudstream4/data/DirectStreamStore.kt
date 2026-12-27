package com.lagradost.cloudstream4.data

import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream4.DesktopPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DirectStreamStore(
    private val file: File = DesktopPaths.playlistsFile,
) {
    private val lock = Any()
    private val _playlists = MutableStateFlow(DesktopStorage.readJson<List<M3uPlaylist>>(file, emptyList()))
    val playlists: StateFlow<List<M3uPlaylist>> = _playlists.asStateFlow()

    private fun mutate(transform: (List<M3uPlaylist>) -> List<M3uPlaylist>) {
        synchronized(lock) {
            val next = transform(_playlists.value)
            _playlists.value = next
            runCatching { DesktopStorage.writeJsonAtomic(file, next) }
        }
    }

    suspend fun importFromUrl(name: String, url: String): Result<M3uPlaylist> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedUrl = url.trim()
            require(trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")) {
                "Playlist URL must start with http:// or https://"
            }
            val text = app.get(trimmedUrl).text
            val channels = M3uPlaylistParser.parse(text)
            require(channels.isNotEmpty()) { "No playable channels found in playlist." }
            val playlist = M3uPlaylist(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifEmpty { trimmedUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Imported Playlist" } },
                source = trimmedUrl,
                channels = channels,
                updatedAtMs = System.currentTimeMillis(),
            )
            mutate { list -> listOf(playlist) + list.filterNot { it.source == trimmedUrl } }
            playlist
        }
    }

    suspend fun importFromFile(name: String, sourceFile: File): Result<M3uPlaylist> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "Playlist file does not exist." }
            val channels = M3uPlaylistParser.parse(sourceFile.readText(Charsets.UTF_8))
            require(channels.isNotEmpty()) { "No playable channels found in playlist file." }
            val playlist = M3uPlaylist(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifEmpty { sourceFile.nameWithoutExtension },
                source = sourceFile.absolutePath,
                channels = channels,
                updatedAtMs = System.currentTimeMillis(),
            )
            mutate { list -> listOf(playlist) + list.filterNot { it.source == sourceFile.absolutePath } }
            playlist
        }
    }

    suspend fun refreshPlaylist(id: String): Result<M3uPlaylist> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = _playlists.value.firstOrNull { it.id == id }
                ?: error("Playlist not found.")
            val content = if (existing.source.startsWith("http://") || existing.source.startsWith("https://")) {
                app.get(existing.source).text
            } else {
                File(existing.source).readText(Charsets.UTF_8)
            }
            val channels = M3uPlaylistParser.parse(content)
            require(channels.isNotEmpty()) { "Refreshed playlist contained no channels." }
            val updated = existing.copy(channels = channels, updatedAtMs = System.currentTimeMillis())
            mutate { list -> list.map { if (it.id == id) updated else it } }
            updated
        }
    }

    fun removePlaylist(id: String) {
        mutate { list -> list.filterNot { it.id == id } }
    }

    fun replaceAll(playlists: List<M3uPlaylist>) {
        mutate { playlists }
    }
}
