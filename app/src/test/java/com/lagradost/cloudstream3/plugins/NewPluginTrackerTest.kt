package com.lagradost.cloudstream3.plugins

import com.lagradost.cloudstream4.viewmodels.NewPluginTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewPluginTrackerTest {
    @Test
    fun firstFetchMarksExistingPluginsAsKnownAndNoneAsNew() {
        val result = NewPluginTracker.onRepositoryFetched(
            previous = null,
            currentPluginIds = listOf("a", "b"),
        )

        assertEquals(setOf("a", "b"), result.state.knownPluginIds)
        assertTrue(result.newPluginIds.isEmpty())
        assertTrue(result.state.newPluginIds.isEmpty())
    }

    @Test
    fun newlyAddedPluginIsMarkedNewAndPersistsAcrossRefreshes() {
        val first = NewPluginTracker.onRepositoryFetched(null, listOf("a", "b"))
        val second = NewPluginTracker.onRepositoryFetched(
            previous = first.state,
            currentPluginIds = listOf("a", "b", "c"),
        )

        assertEquals(setOf("a", "b", "c"), second.state.knownPluginIds)
        assertEquals(setOf("c"), second.newPluginIds)
        assertEquals(setOf("c"), second.state.newPluginIds)

        val third = NewPluginTracker.onRepositoryFetched(
            previous = second.state,
            currentPluginIds = listOf("a", "b", "c"),
        )

        assertEquals(setOf("c"), third.newPluginIds)
    }

    @Test
    fun existingPluginUpdateDoesNotBecomeNew() {
        val first = NewPluginTracker.onRepositoryFetched(null, listOf("a", "b"))
        val refresh = NewPluginTracker.onRepositoryFetched(
            previous = first.state,
            currentPluginIds = listOf("a", "b"),
        )

        assertTrue(refresh.newPluginIds.isEmpty())
    }

    @Test
    fun acknowledgingPluginClearsNewIndicator() {
        val first = NewPluginTracker.onRepositoryFetched(null, listOf("a"))
        val second = NewPluginTracker.onRepositoryFetched(first.state, listOf("a", "b"))
        val acknowledged = NewPluginTracker.acknowledge(second.state, "b")

        assertFalse("b" in acknowledged.newPluginIds)
        val third = NewPluginTracker.onRepositoryFetched(acknowledged, listOf("a", "b"))
        assertTrue(third.newPluginIds.isEmpty())
    }

    @Test
    fun installingNewPluginClearsNewIndicator() {
        val first = NewPluginTracker.onRepositoryFetched(null, listOf("a"))
        val second = NewPluginTracker.onRepositoryFetched(first.state, listOf("a", "b"))
        val third = NewPluginTracker.onRepositoryFetched(
            previous = second.state,
            currentPluginIds = listOf("a", "b"),
            installedPluginIds = listOf("b"),
        )

        assertTrue(third.newPluginIds.isEmpty())
        assertTrue(third.state.newPluginIds.isEmpty())
    }

    @Test
    fun newPluginRemovedFromRepositoryIsDropped() {
        val first = NewPluginTracker.onRepositoryFetched(null, listOf("a"))
        val second = NewPluginTracker.onRepositoryFetched(first.state, listOf("a", "b"))
        val third = NewPluginTracker.onRepositoryFetched(second.state, listOf("a"))

        assertTrue(third.newPluginIds.isEmpty())
        assertEquals(setOf("a", "b"), third.state.knownPluginIds)
    }

    @Test
    fun removedAndReaddedRepositoryStartsFreshWithoutMarkingEverythingNew() {
        val removed = null // Repository tracking data is deleted on repository removal.
        val firstAfterReadd = NewPluginTracker.onRepositoryFetched(
            previous = removed,
            currentPluginIds = listOf("a", "b"),
        )

        assertTrue(firstAfterReadd.newPluginIds.isEmpty())
        assertEquals(setOf("a", "b"), firstAfterReadd.state.knownPluginIds)
    }
}
