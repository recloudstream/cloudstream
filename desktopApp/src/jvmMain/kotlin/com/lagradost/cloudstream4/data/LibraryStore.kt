package com.lagradost.cloudstream4.data

import com.lagradost.cloudstream4.DesktopPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

class LibraryStore(
    private val file: File = DesktopPaths.libraryFile,
) {
    private val lock = Any()
    private val _snapshot = MutableStateFlow(DesktopStorage.readJson(file, LibrarySnapshot()))
    val snapshot: StateFlow<LibrarySnapshot> = _snapshot.asStateFlow()

    private fun mutate(transform: (LibrarySnapshot) -> LibrarySnapshot) {
        synchronized(lock) {
            val next = transform(_snapshot.value)
            _snapshot.value = next
            runCatching { DesktopStorage.writeJsonAtomic(file, next) }
        }
    }

    fun getItem(id: String): LibraryItem? = _snapshot.value.items.firstOrNull { it.id == id }

    fun itemId(apiName: String, url: String): String = "$apiName::$url"

    fun upsertItem(item: LibraryItem) {
        val now = System.currentTimeMillis()
        mutate { current ->
            val updated = item.copy(updatedAtMs = now)
            val without = current.items.filterNot { it.id == item.id }
            current.copy(items = listOf(updated) + without)
        }
    }

    fun setWatchStatus(
        apiName: String,
        url: String,
        title: String,
        type: String,
        posterUrl: String?,
        year: Int?,
        score: Double?,
        status: WatchStatus,
        totalEpisodes: Int? = null,
    ) {
        val id = itemId(apiName, url)
        val existing = getItem(id)
        val now = System.currentTimeMillis()
        upsertItem(
            existing?.copy(
                title = title,
                type = type,
                posterUrl = posterUrl ?: existing.posterUrl,
                year = year ?: existing.year,
                score = score ?: existing.score,
                status = status,
                totalEpisodes = totalEpisodes ?: existing.totalEpisodes,
                updatedAtMs = now,
            ) ?: LibraryItem(
                id = id,
                title = title,
                url = url,
                apiName = apiName,
                type = type,
                posterUrl = posterUrl,
                year = year,
                score = score,
                status = status,
                totalEpisodes = totalEpisodes,
                addedAtMs = now,
                updatedAtMs = now,
            )
        )
    }

    fun toggleFavorite(
        apiName: String,
        url: String,
        title: String,
        type: String,
        posterUrl: String?,
        year: Int? = null,
        score: Double? = null,
    ) {
        val id = itemId(apiName, url)
        val existing = getItem(id)
        val now = System.currentTimeMillis()
        upsertItem(
            existing?.copy(
                isFavorite = !existing.isFavorite,
                updatedAtMs = now,
            ) ?: LibraryItem(
                id = id,
                title = title,
                url = url,
                apiName = apiName,
                type = type,
                posterUrl = posterUrl,
                year = year,
                score = score,
                status = WatchStatus.PlanToWatch,
                isFavorite = true,
                addedAtMs = now,
                updatedAtMs = now,
            )
        )
    }

    fun toggleEpisodeWatched(
        apiName: String,
        url: String,
        title: String,
        type: String,
        posterUrl: String?,
        episodeKey: String,
        totalEpisodes: Int? = null,
    ) {
        val id = itemId(apiName, url)
        val existing = getItem(id)
        val watched = existing?.watchedEpisodes.orEmpty()
        val nextWatched = if (episodeKey in watched) watched - episodeKey else watched + episodeKey
        val now = System.currentTimeMillis()
        val autoStatus = when {
            existing != null -> existing.status
            nextWatched.isNotEmpty() -> WatchStatus.Watching
            else -> WatchStatus.PlanToWatch
        }
        upsertItem(
            existing?.copy(
                watchedEpisodes = nextWatched,
                totalEpisodes = totalEpisodes ?: existing.totalEpisodes,
                status = autoStatus,
                updatedAtMs = now,
            ) ?: LibraryItem(
                id = id,
                title = title,
                url = url,
                apiName = apiName,
                type = type,
                posterUrl = posterUrl,
                status = autoStatus,
                watchedEpisodes = nextWatched,
                totalEpisodes = totalEpisodes,
                addedAtMs = now,
                updatedAtMs = now,
            )
        )
    }

    fun removeItem(id: String) {
        mutate { current ->
            current.copy(items = current.items.filterNot { it.id == id })
        }
    }

    fun recordHistory(entry: WatchHistoryEntry) {
        val now = System.currentTimeMillis()
        mutate { current ->
            val updated = entry.copy(watchedAtMs = now)
            val filtered = current.history.filterNot {
                it.itemId == entry.itemId && it.episodeKey == entry.episodeKey
            }
            val nextHistory = (listOf(updated) + filtered).take(200)
            val items = if (entry.episodeKey != null) {
                current.items.map { item ->
                    if (item.id == entry.itemId) {
                        item.copy(
                            watchedEpisodes = item.watchedEpisodes + entry.episodeKey,
                            status = if (item.status == WatchStatus.PlanToWatch) WatchStatus.Watching else item.status,
                            updatedAtMs = now,
                        )
                    } else item
                }
            } else {
                current.items
            }
            current.copy(history = nextHistory, items = items)
        }
    }

    fun clearHistory() {
        mutate { it.copy(history = emptyList()) }
    }

    fun removeHistoryEntry(itemId: String, episodeKey: String?) {
        mutate { current ->
            current.copy(
                history = current.history.filterNot { it.itemId == itemId && it.episodeKey == episodeKey }
            )
        }
    }

    fun addSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        mutate { current ->
            val updated = (listOf(trimmed) + current.searchHistory.filterNot { it.equals(trimmed, ignoreCase = true) }).take(20)
            current.copy(searchHistory = updated)
        }
    }

    fun removeSearchQuery(query: String) {
        mutate { current ->
            current.copy(searchHistory = current.searchHistory.filterNot { it == query })
        }
    }

    fun clearSearchHistory() {
        mutate { it.copy(searchHistory = emptyList()) }
    }

    fun replaceSnapshot(snapshot: LibrarySnapshot) {
        mutate { snapshot }
    }
}
