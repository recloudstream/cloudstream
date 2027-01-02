package com.lagradost.cloudstream4.viewmodels

import androidx.annotation.WorkerThread
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.APIHolder.unixTimeMS
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.cmap
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.APIRepository.Companion.isInvalidData
import com.lagradost.cloudstream4.Database
import com.lagradost.cloudstream4.compose.ImmutableSearchResponse
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeout
import java.util.WeakHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid


data class ImmutableAPIRepository(val api: MainAPI) {
    companion object {
        // 2 minute timeout to prevent bad extensions/extractors from hogging the resources
        // No real provider should take longer, so we hard kill them.
        private const val DEFAULT_TIMEOUT_MS = 120_000L
        private const val MAX_TIMEOUT_MS = 4 * DEFAULT_TIMEOUT_MS
        private const val MIN_TIMEOUT_MS = 5_000L

        private fun getTimeout(desiredMs: Long?): Long {
            return (desiredMs ?: DEFAULT_TIMEOUT_MS).coerceIn(
                MIN_TIMEOUT_MS,
                MAX_TIMEOUT_MS
            )
        }

        suspend fun <T> request(
            requestedTimeoutMs: Long?,
            @WorkerThread work: suspend CoroutineScope.() -> T
        ): Result<T> =
            runCatching {
                withTimeout(getTimeout(requestedTimeoutMs).milliseconds, work)
            }
    }

    @WorkerThread
    @Throws
    private suspend fun getMainPage(page: Int, data: MainPageData): HomePageResponse? =
        api.getMainPage(
            page,
            MainPageRequest(data.name, data.data, data.horizontalImages)
        )


    @WorkerThread
    suspend fun load(url: String): Result<ImmutableSearchResponse> = request(api.loadTimeoutMs) {
        /** To preserve cache behavior between the new API and the old, we use the old cache here */
        if (isInvalidData(url)) throw ErrorLoadingException("Blank url")
        val fixedUrl = api.fixUrl(url)
        val cachedData = APIRepository.findCache(name = api.name, url = fixedUrl)
        if(cachedData != null) {
            return@request ImmutableSearchResponse.from(cachedData)
        }
        val response = api.load(fixedUrl) ?: throw ErrorLoadingException("No data")
        response.tags = response.tags?.filter { it.isNotBlank() }
        APIRepository.insertCache(name = api.name, url = fixedUrl, response)
        ImmutableSearchResponse.from(response)
    }

    @WorkerThread
    suspend fun loadHomepage(rowsRequested: Set<String>): Result<List<HomePageResponse?>> =
        request(api.getMainPageTimeoutMs) {
            val delta = api.lastHomepageRequest - unixTimeMS
            api.lastHomepageRequest = unixTimeMS
            if (delta > 0) {
                delay(delta.milliseconds)
            }

            val pages = api.mainPage.filter { rowsRequested.contains(it.name) }

            if (api.sequentialMainPage) {
                return@request pages.mapIndexed { index, data ->
                    if (index > 0) {
                        delay(api.sequentialMainPageDelay.milliseconds)
                    }
                    getMainPage(1, data)
                }
            }

            return@request pages.cmap { data ->
                getMainPage(1, data)
            }
        }

    @WorkerThread
    suspend fun loadHomepage(
        page: Int,
        name: String
    ): Result<List<HomePageResponse?>> = request(api.getMainPageTimeoutMs) {
        val delta = api.lastHomepageRequest - unixTimeMS
        api.lastHomepageRequest = unixTimeMS
        if (delta > 0) {
            delay(delta.milliseconds)
        }

        val pages = api.mainPage
        val requestedData = pages.firstOrNull { it.name == name }

        if (requestedData != null) {
            return@request listOf(getMainPage(page, requestedData))
        }

        if (api.sequentialMainPage) {
            return@request pages.mapIndexed { index, data ->
                if (index > 0) {
                    delay(api.sequentialMainPageDelay.milliseconds)
                }
                getMainPage(page, data)
            }
        }

        return@request pages.cmap { data ->
            getMainPage(page, data)
        }
    }
}

interface PlatformAccountRepository {
    fun set(account : Int, id : Int, value : ImmutableSearchResponse?)
    suspend fun notifyLoadAccount(account: Int)
    /**
     * account -> (id -> response)
     */
    val flow : Flow<PersistentMap<Int, PersistentMap<Int, ImmutableSearchResponse>>>
}

interface PlatformRepository {
    /**
     * The reason why we have this function in the repository is because
     * the api might not have been loaded yet, so this function acts as a delay
     * */
    suspend fun getApi(name: String): MainAPI?

    val reloadHomepage : Channel<Unit>

    /**
     * id -> response
     */
    val continueWatching : PlatformAccountRepository

    /**
     * internal id (bookmark type) -> (id -> response)
     */
    val bookmarks : PlatformAccountRepository

    companion object {
        private val uuidMap = WeakHashMap<MainAPI, Uuid>()

        /**
         * Just makes the uuid a bit more stable for e.g. ui stuff.
         *
         * Synchronized as we want weak references (no concurrent weak hashmap exists),
         * but also no crashes as there is no guarantee on calling thread,
         * and we are quite sure that there is no hard contention here.
         * */
        @Synchronized
        private fun getSameUuid(api: MainAPI): Uuid {
            return uuidMap.getOrPut(api) { Uuid.random() }
        }
    }

    fun getAllApis(database: Database): List<ImmutableAPI> {
        val pinnedSet = database.general.pinnedProviders.get()
        return APIHolder.apis.withLock {
            APIHolder.apis.map { api ->
                ImmutableAPI(
                    uuid = getSameUuid(api),
                    name = api.name,
                    language = api.lang,
                    sourcePlugin = api.sourcePlugin,
                    supportedTypes = api.supportedTypes.toPersistentSet(),
                    isPinned = pinnedSet.contains(api.name),
                    hasMainPage = api.hasMainPage
                )
            }
        }
    }
}