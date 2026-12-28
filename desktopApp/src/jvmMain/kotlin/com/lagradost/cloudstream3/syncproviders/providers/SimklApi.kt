@file:Suppress("unused")

package com.lagradost.cloudstream3.syncproviders.providers

import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.syncproviders.SyncIdName

open class SimklApi : SyncAPI {
    override val syncIdName: SyncIdName = SyncIdName.Simkl
    override var requireLibraryRefresh: Boolean = false
}
