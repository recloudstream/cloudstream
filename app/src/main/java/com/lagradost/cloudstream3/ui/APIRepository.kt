package com.lagradost.cloudstream3.ui

import com.lagradost.cloudstream3.APIHolder.unixTime
import com.lagradost.cloudstream3.APIHolder.unixTimeMS
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity.Companion.afterPluginsLoadedEvent
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.safeApiCall
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.utils.Coroutines.atomicListOf
import com.lagradost.cloudstream3.utils.DataStore
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream4.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable

class APIRepository(val api: MainAPI) {
    companion object {
        // 2 minute timeout to prevent bad extensions/extractors from hogging the resources
        // No real provider should take longer, so we hard kill them.
        private const val DEFAULT_TIMEOUT = 120_000L
        private const val MAX_TIMEOUT = 4 * DEFAULT_TIMEOUT
        private const val MIN_TIMEOUT = 5_000L

        var dubStatusActive = HashSet<DubStatus>()

        val noneApi = object : MainAPI() {
            override var name = "None"
            override val supportedTypes = emptySet<TvType>()
            override var lang = ""
        }
        val randomApi = object : MainAPI() {
            override var name = "Random"
            override val supportedTypes = emptySet<TvType>()
            override var lang = ""
        }

        fun isInvalidData(data: String): Boolean {
            return data.isEmpty() || data == "[]" || data == "about:blank"
        }

        data class SavedLoadResponse(
            val unixTime: Long,
            val response: LoadResponse,
            val hash: Pair<String, String>
        )

        @Serializable
        data class SavedHomePageResponse(
            val unixTime: Long,
            val response: List<HomePageResponse?>,
            val hash: Pair<String, Pair<Int, Int?>>
        )

        private val cache = atomicListOf<SavedLoadResponse>()
        private var cacheIndex: Int = 0
        const val CACHE_SIZE = 20

        private val homeCache = atomicListOf<SavedHomePageResponse>()
        private var homeCacheIndex: Int = 0
        const val HOME_CACHE_SIZE = 20
        const val HOME_CACHE_FOLDER = "home_cache"

        init {
            afterPluginsLoadedEvent += { forceReload ->
                if (forceReload) clearCache()
            }
        }

        fun getTimeout(desired: Long?): Long {
            return (desired ?: DEFAULT_TIMEOUT).coerceIn(MIN_TIMEOUT, MAX_TIMEOUT)
        }

        fun clearCache(apiName: String? = null) {
            if (apiName == null) {
                cache.clear()
                homeCache.clear()
                CloudStreamApp.removeKeys(HOME_CACHE_FOLDER)
            } else {
                homeCache.withLock {
                    homeCache.removeAll { it.hash.first == apiName }
                }
                val prefix = DataStore.getFolderName(HOME_CACHE_FOLDER, "${apiName}_")
                CloudStreamApp.getKeys(HOME_CACHE_FOLDER)?.forEach { key ->
                    if (key.startsWith(prefix)) {
                        CloudStreamApp.removeKey(key)
                    }
                }
            }
        }

        fun getEffectiveHomepageCacheTtl(maxHomepageCacheTimeMs: Long?): Long {
            val userTtl = (CloudStreamApp.context?.let {
                AppSettings(it).player.homepageCacheMinutes.get() * 60L
            } ?: 0L).coerceAtLeast(0L)
            return maxHomepageCacheTimeMs?.let { minOf(userTtl, it / 1000L).coerceAtLeast(0L) } ?: userTtl
        }

        private fun putHomeCache(entry: SavedHomePageResponse) {
            homeCache.withLock {
                val existingIndex = homeCache.indexOfFirst { it.hash == entry.hash }
                if (existingIndex >= 0) {
                    homeCache[existingIndex] = entry
                } else if (homeCache.size >= HOME_CACHE_SIZE) {
                    homeCache[homeCacheIndex] = entry // rolling cache
                    homeCacheIndex = (homeCacheIndex + 1) % HOME_CACHE_SIZE
                } else {
                    homeCache.add(entry)
                }
            }
        }

        private fun getCachedHomePage(
            apiName: String,
            maxHomepageCacheTimeMs: Long? = null,
            page: Int = 1,
            nameIndex: Int? = null
        ): List<HomePageResponse?>? {
            val cacheTtl = getEffectiveHomepageCacheTtl(maxHomepageCacheTimeMs)
            if (cacheTtl <= 0L) return null
            val lookingForHash = Pair(apiName, Pair(page, nameIndex))
            homeCache.withLock {
                homeCache.firstOrNull { item -> item.hash == lookingForHash && unixTime - item.unixTime < cacheTtl }?.response
            }?.let { return it }

            val cachedOnDisk = CloudStreamApp.getKey<SavedHomePageResponse>(
                HOME_CACHE_FOLDER,
                "${apiName}_${page}_${nameIndex}"
            )
            if (cachedOnDisk != null && unixTime - cachedOnDisk.unixTime < cacheTtl) {
                putHomeCache(cachedOnDisk)
                return cachedOnDisk.response
            }
            return null
        }

        fun hasHomePageCache(
            apiName: String,
            maxHomepageCacheTimeMs: Long? = null,
            page: Int = 1,
            nameIndex: Int? = null
        ): Boolean = getCachedHomePage(apiName, maxHomepageCacheTimeMs, page, nameIndex) != null
    }

    val hasMainPage = api.hasMainPage
    val providerType = api.providerType
    val name = api.name
    val mainUrl = api.mainUrl
    val mainPage = api.mainPage
    val hasQuickSearch = api.hasQuickSearch
    val vpnStatus = api.vpnStatus

    suspend fun load(url: String): Resource<LoadResponse> {
        return safeApiCall {
            withTimeout(getTimeout(api.loadTimeoutMs)) {
                if (isInvalidData(url)) throw ErrorLoadingException()
                val fixedUrl = api.fixUrl(url)
                val lookingForHash = Pair(api.name, fixedUrl)

                val cached = cache.withLock {
                    var found: LoadResponse? = null
                    for (item in cache) {
                        // 10 min save
                        if (item.hash == lookingForHash && (unixTime - item.unixTime) < 60 * 10) {
                            found = item.response
                            break
                        }
                    }
                    found
                }

                if (cached != null) return@withTimeout cached
                api.load(fixedUrl)?.also { response ->
                    // Remove all blank tags as early as possible
                    response.tags = response.tags?.filter { it.isNotBlank() }
                    val add = SavedLoadResponse(unixTime, response, lookingForHash)

                    cache.withLock {
                        if (cache.size > CACHE_SIZE) {
                            cache[cacheIndex] = add // rolling cache
                            cacheIndex = (cacheIndex + 1) % CACHE_SIZE
                        } else {
                            cache.add(add)
                        }
                    }
                } ?: throw ErrorLoadingException()
            }
        }
    }

    suspend fun search(query: String, page: Int): Resource<SearchResponseList> {
        if (query.isEmpty())
            return Resource.Success(newSearchResponseList(emptyList()))

        return safeApiCall {
            withTimeout(getTimeout(api.searchTimeoutMs)) {
                (api.search(query, page)
                    ?: throw ErrorLoadingException())
                //                .filter { typesActive.contains(it.type) }
            }
        }
    }

    suspend fun quickSearch(query: String): Resource<SearchResponseList> {
        if (query.isEmpty())
            return Resource.Success(newSearchResponseList(emptyList()))

        return safeApiCall {
            withTimeout(getTimeout(api.quickSearchTimeoutMs)) {
                newSearchResponseList(
                    api.quickSearch(query) ?: throw ErrorLoadingException(),
                    false
                )
            }
        }
    }

    suspend fun waitForHomeDelay() {
        val delta = api.sequentialMainPageScrollDelay + api.lastHomepageRequest - unixTimeMS
        if (delta < 0) return
        delay(delta)
    }

    suspend fun getMainPage(page: Int, nameIndex: Int? = null, forceReload: Boolean = false): Resource<List<HomePageResponse?>> {
        val lookingForHash = Pair(api.name, Pair(page, nameIndex))
        val cacheTtl = getEffectiveHomepageCacheTtl(api.maxHomepageCacheTime)
        val isCacheEnabled = cacheTtl > 0L
        val diskKey = "${api.name}_${page}_${nameIndex}"

        if (!forceReload) {
            getCachedHomePage(api.name, api.maxHomepageCacheTime, page, nameIndex)?.let {
                return Resource.Success(it)
            }
        }

        return safeApiCall {
            withTimeout(getTimeout(api.getMainPageTimeoutMs)) {
                api.lastHomepageRequest = unixTimeMS

                val res = nameIndex?.let { api.mainPage.getOrNull(it) }?.let { data ->
                    listOf(
                        api.getMainPage(
                            page,
                            MainPageRequest(data.name, data.data, data.horizontalImages)
                        )
                    )
                } ?: run {
                    if (api.sequentialMainPage) {
                        var first = true
                        api.mainPage.map { data ->
                            if (!first) // dont want to sleep on first request
                                delay(api.sequentialMainPageDelay)
                            first = false

                            api.getMainPage(
                                page,
                                MainPageRequest(data.name, data.data, data.horizontalImages)
                            )
                        }
                    } else {
                        with(CoroutineScope(coroutineContext)) {
                            api.mainPage.map { data ->
                                async {
                                    api.getMainPage(
                                        page,
                                        MainPageRequest(data.name, data.data, data.horizontalImages)
                                    )
                                }
                            }.map { it.await() }
                        }
                    }
                }

                if (isCacheEnabled && res.isNotEmpty()) {
                    val add = SavedHomePageResponse(unixTime, res, lookingForHash)
                    putHomeCache(add)
                    CloudStreamApp.setKey(HOME_CACHE_FOLDER, diskKey, add)
                }

                res
            }
        }
    }

    suspend fun extractorVerifierJob(extractorData: String?) {
        safeApiCall {
            api.extractorVerifierJob(extractorData)
        }
    }

    suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        if (isInvalidData(data)) return false // this makes providers cleaner
        return try {
            withTimeout(getTimeout(api.loadLinksTimeoutMs)) {
                api.loadLinks(data, isCasting, subtitleCallback, callback)
            }
        } catch (throwable: Throwable) {
            logError(throwable)
            return false
        }
    }
}
