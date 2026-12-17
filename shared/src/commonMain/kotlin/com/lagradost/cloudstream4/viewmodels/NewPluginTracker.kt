package com.lagradost.cloudstream4.viewmodels

import androidx.compose.runtime.Immutable

/**
 * Pure tracking logic for detecting plugins that were newly added to an existing repository.
 *
 * The first time a repository is seen, all of its plugins are recorded as known and none are
 * marked as new. On later fetches, plugins that were not seen before are marked as new. A plugin
 * stays marked as new across refreshes until it is acknowledged (installed or opened) or removed
 * from the repository.
 */
object NewPluginTracker {
    @Immutable
    data class State(
        val knownPluginIds: Set<String> = emptySet(),
        val newPluginIds: Set<String> = emptySet(),
    )

    data class UpdateResult(
        val state: State,
        val newPluginIds: Set<String>,
    )

    fun onRepositoryFetched(
        previous: State?,
        currentPluginIds: Collection<String>,
        installedPluginIds: Collection<String> = emptySet(),
    ): UpdateResult {
        val current = currentPluginIds.toSet()

        if (previous == null) {
            return UpdateResult(
                state = State(knownPluginIds = current),
                newPluginIds = emptySet(),
            )
        }

        val newlyAdded = current - previous.knownPluginIds
        val pendingNew = (previous.newPluginIds + newlyAdded)
            .intersect(current)
            .minus(installedPluginIds.toSet())

        return UpdateResult(
            state = State(
                knownPluginIds = previous.knownPluginIds + current,
                newPluginIds = pendingNew,
            ),
            newPluginIds = pendingNew,
        )
    }

    fun acknowledge(state: State, pluginId: String): State {
        if (pluginId !in state.newPluginIds) return state
        return state.copy(newPluginIds = state.newPluginIds - pluginId)
    }
}
