@file:OptIn(Prerelease::class)

package com.lagradost.cloudstream3

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchSupportApiTest {
    @Test
    fun searchSupportDefaultsToTrueAndCanBeDisabled() {
        val defaultApi = object : MainAPI() {}
        val noSearchApi = object : MainAPI() {
            override val hasSearchSupport = false
        }

        assertTrue(defaultApi.hasSearchSupport)
        assertFalse(noSearchApi.hasSearchSupport)
    }
}
