package com.lagradost.cloudstream3.plugins

import android.content.Context
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.removeKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream4.viewmodels.NewPluginTracker
import kotlinx.serialization.Serializable

private const val NEW_PLUGIN_TRACKING_FOLDER = "NEW_PLUGIN_TRACKING"

@Serializable
private data class StoredNewPluginState(
    val knownPluginIds: List<String> = emptyList(),
    val newPluginIds: List<String> = emptyList(),
)

private fun StoredNewPluginState.toState() = NewPluginTracker.State(
    knownPluginIds = knownPluginIds.toSet(),
    newPluginIds = newPluginIds.toSet(),
)

private fun NewPluginTracker.State.toStored() = StoredNewPluginState(
    knownPluginIds = knownPluginIds.toList(),
    newPluginIds = newPluginIds.toList(),
)

object NewPluginTrackerStore {
    private val lock = Any()

    fun pluginId(pluginUrl: String, internalName: String): String =
        pluginUrl.ifBlank { "internal:$internalName" }

    private fun read(context: Context, repositoryUrl: String): NewPluginTracker.State? {
        return context.getKey<StoredNewPluginState>(
            NEW_PLUGIN_TRACKING_FOLDER,
            repositoryUrl
        )?.toState()
    }

    private fun write(context: Context, repositoryUrl: String, state: NewPluginTracker.State) {
        context.setKey(NEW_PLUGIN_TRACKING_FOLDER, repositoryUrl, state.toStored())
    }

    fun onRepositoryFetched(
        context: Context,
        repositoryUrl: String,
        currentPluginIds: Collection<String>,
        installedPluginIds: Collection<String> = emptySet(),
    ): Set<String> = synchronized(lock) {
        val result = NewPluginTracker.onRepositoryFetched(
            previous = read(context, repositoryUrl),
            currentPluginIds = currentPluginIds,
            installedPluginIds = installedPluginIds,
        )
        write(context, repositoryUrl, result.state)
        result.newPluginIds
    }

    fun acknowledge(context: Context, repositoryUrl: String, pluginId: String) {
        synchronized(lock) {
            val previous = read(context, repositoryUrl) ?: return
            val newState = NewPluginTracker.acknowledge(previous, pluginId)
            if (newState != previous) {
                write(context, repositoryUrl, newState)
            }
        }
    }

    fun removeRepository(context: Context, repositoryUrl: String) {
        synchronized(lock) {
            context.removeKey(NEW_PLUGIN_TRACKING_FOLDER, repositoryUrl)
        }
    }
}
