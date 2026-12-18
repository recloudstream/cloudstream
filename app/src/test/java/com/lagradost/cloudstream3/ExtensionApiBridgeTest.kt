@file:OptIn(com.lagradost.cloudstream3.Prerelease::class)

package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionApiBridgeTest {
    @Test
    fun disabledSearchProviderIsNotSearched() = runBlocking {
        var searchCalls = 0
        var quickSearchCalls = 0
        val api = object : MainAPI() {
            override var name = "NoSearch"
            override var mainUrl = "https://example.com"
            override val hasSearchSupport = false
            override suspend fun search(query: String): List<SearchResponse>? {
                searchCalls++
                return emptyList()
            }

            override suspend fun quickSearch(query: String): List<SearchResponse>? {
                quickSearchCalls++
                return emptyList()
            }
        }
        val repo = APIRepository(api)

        assertTrue(repo.search("query", 1) is Resource.Success)
        assertTrue(repo.quickSearch("query") is Resource.Success)
        assertEquals(0, searchCalls)
        assertEquals(0, quickSearchCalls)
    }
}
