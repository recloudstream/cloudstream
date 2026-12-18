package com.lagradost.cloudstream3.syncproviders.providers

import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.syncproviders.AuthData
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.syncproviders.SyncIdName
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.library.ListSorting
import com.lagradost.cloudstream3.utils.Coroutines.ioWork
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllFavorites
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllWatchStateIds
import com.lagradost.cloudstream3.utils.DataStoreHelper.getBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getResultWatchState
import com.lagradost.cloudstream3.utils.txt

class LocalList : SyncAPI() {
    override val name = "Local"
    override val idPrefix = "local"

    override val icon: Int = R.drawable.ic_baseline_storage_24
    override val requiresLogin = false
    override val createAccountUrl = null
    override var requireLibraryRefresh = true
    override val syncIdName = SyncIdName.LocalList

    override suspend fun library(auth : AuthData?): SyncAPI.LibraryMetadata? {
        val watchStatusIds = ioWork {
            getAllWatchStateIds()?.map { id ->
                Pair(id, getResultWatchState(id))
            }
        }?.distinctBy { it.first } ?: emptyList()

        val list = ioWork {
            // Display only the requested tabs without changing persisted watch IDs.
            // Subscriptions and older watch states remain stored, merely hidden here.
            val phone = com.lagradost.cloudstream3.ui.settings.Globals.isLayout(
                com.lagradost.cloudstream3.ui.settings.Globals.PHONE
            ) && !com.lagradost.cloudstream3.ui.settings.Globals.isLayout(
                com.lagradost.cloudstream3.ui.settings.Globals.TV or
                    com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
            )
            val tabOrder = if (phone) listOf(
                WatchType.WATCHING,
                WatchType.PLANTOWATCH,
                WatchType.COMPLETED,
            ) else listOf(
                WatchType.PLANTOWATCH,
                WatchType.WATCHING,
                WatchType.COMPLETED,
            )
            val baseMap = tabOrder.associate { it.stringRes to emptyList<SyncAPI.LibraryItem>() } +
                mapOf(R.string.favorites_list_name to emptyList())

            // Old saved states (on-hold / dropped) are not part of WatchType anymore and
            // resolve to NONE - skip them so no empty "None" tab is created.
            val watchStatusMap = watchStatusIds
                .filter { it.second != WatchType.NONE }
                .groupBy { it.second.stringRes }.mapValues { group ->
                group.value.mapNotNull {
                    getBookmarkedData(it.first)?.toLibraryItem(it.first.toString())
                }
            }

            val favoritesMap = mapOf(R.string.favorites_list_name to getAllFavorites().mapNotNull {
                it.toLibraryItem()
            })

            baseMap + watchStatusMap + favoritesMap
        }

        return LibraryMetadata(
            list.map { LibraryList(txt(it.key), it.value) },
            setOf(
                ListSorting.AlphabeticalA,
                ListSorting.AlphabeticalZ,
                ListSorting.UpdatedNew,
                ListSorting.UpdatedOld,
                ListSorting.ReleaseDateNew,
                ListSorting.ReleaseDateOld,
//                ListSorting.RatingHigh,
//                ListSorting.RatingLow,

            )
        )
    }
}