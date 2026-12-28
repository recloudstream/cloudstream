@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.syncproviders

import com.lagradost.cloudstream3.syncproviders.providers.SimklApi

/**
 * Minimal desktop JVM no-op shims for Android OAuth sync classes referenced by extensions
 * such as `CineStream` (`CineSimklProvider`). Personal list syncing returns unauthenticated/empty
 * so the extension's catalog and search providers still load and work normally on desktop.
 */
data class AuthUser(
    val id: Int = 0,
    val name: String = "",
    val profilePicture: String? = null,
)

interface SyncAPI {
    val syncIdName: SyncIdName
    var requireLibraryRefresh: Boolean

    data class LibraryMetadata(
        val allLibraryLists: List<LibraryList> = emptyList(),
        val supportedListSorting: Set<Any> = emptySet(),
    )

    data class LibraryList(
        val name: Any? = null,
        val items: List<Any> = emptyList(),
    )
}

open class SyncRepo(open val api: SyncAPI) {
    val syncIdName: SyncIdName get() = api.syncIdName

    open fun authUser(): AuthUser? = null

    open suspend fun library(): Result<SyncAPI.LibraryMetadata?> = Result.success(null)
}

open class AccountManager {
    companion object {
        val simklApi: SimklApi = SimklApi()
    }
}
