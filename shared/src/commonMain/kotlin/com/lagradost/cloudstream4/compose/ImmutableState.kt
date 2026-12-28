package com.lagradost.cloudstream4.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import coil3.PlatformContext
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.toUri
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.LiveSearchResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchQuality
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream4.state.UniqueItem
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid


/**
 * UI -> Viewmodel
 *
 * The response from the UI about an action on a ImmutableSearchResponse */
@Immutable
data class SearchResponseAction(
    val response: ImmutableSearchResponse,
    val operation: SearchResponseOperation,
)

/**
 * UI -> ViewModel
 *
 * Action on ImmutableSearchResponse */
enum class SearchResponseOperation {
    /** Open the item in a result view */
    Open,

    /** Show a popup of metadata */
    Metadata,
    OpenInBrowser,
    Play,
}

@Immutable
data class ImmutableWatchPosition(
    val position: Duration,
    val duration: Duration,
)

@Immutable
data class ImmutableWatchEpisode(
    val parentId: Int,
    val episodeId: Int?,
    val episode: Int?,
    val season: Int?,
    val isFromDownload: Boolean,
)

@Immutable
data class ImmutableSearchResponse(
    override val uuid: Uuid = Uuid.random(),
    val name: String,
    val url: String,
    val apiName: String,
    val type: TvType? = null,
    val posterUrl: String? = null,
    val backgroundPosterUrl: String? = null,
    val posterHeaders: PersistentMap<String, String> = persistentMapOf(),
    val id: Int? = null,
    val quality: SearchQuality? = null,
    val score: Score? = null,
    val year: Int? = null,
    val dubStatus: PersistentSet<DubStatus> = persistentSetOf(),
    val episodes: PersistentMap<DubStatus, Int> = persistentMapOf(),
    val language: String? = null,
    /** When was this item last updated? */
    val updateTime: Long? = null,
    /**
     * When was this added to this type of collection?
     *
     * This is separate from updateTime as updateTime may be changed a lot while
     * addedTime stays the same.
     * */
    val addedTime: Long? = null,
    val plot: String? = null,
    val duration: Duration? = null,
    val comingSoon: Boolean? = null,
    val logoUrl: String? = null,
    val contentRating: String? = null,
    val tags: PersistentList<String> = persistentListOf(),
    val actors: PersistentList<ActorData> = persistentListOf(),
    val recommendations: PersistentList<ImmutableSearchResponse> = persistentListOf(),
    val watchPosition: ImmutableWatchPosition? = null,
    val watchEpisode: ImmutableWatchEpisode? = null,
    val syncData: PersistentMap<String, String> = persistentMapOf(),
    val bookmark: Int? = null,
) : UniqueItem {
    @Composable
    fun imageRequest(size: coil3.size.Size? = null): ImageRequest? {
        val context = LocalPlatformContext.current
        return remember(context, posterUrl, backgroundPosterUrl, posterHeaders, size) {
            imageRequest(context, size)
        }
    }

    @Composable
    fun backgroundImageRequest(): ImageRequest? {
        val context = LocalPlatformContext.current
        return remember(context, posterUrl, backgroundPosterUrl, posterHeaders) {
            backgroundImageRequest(context)
        }
    }

    @Composable
    fun logoImageRequest(): ImageRequest? {
        val context = LocalPlatformContext.current
        return remember(context, logoUrl, posterHeaders) {
            logoImageRequest(context)
        }
    }

    fun logoImageRequest(context: PlatformContext): ImageRequest? =
        buildImageRequest(context = context, url = logoUrl, headers = posterHeaders, size = null)

    fun backgroundImageRequest(context: PlatformContext): ImageRequest? =
        buildImageRequest(
            size = null,
            context = context, url = if (backgroundPosterUrl.isNullOrBlank()) {
                posterUrl
            } else {
                backgroundPosterUrl
            }, headers = posterHeaders
        )


    fun imageRequest(context: PlatformContext, size: coil3.size.Size?): ImageRequest? =
        buildImageRequest(
            context = context,
            size = size,
            url =
                if (posterUrl.isNullOrBlank()) {
                    backgroundPosterUrl
                } else {
                    posterUrl
                }, headers = posterHeaders
        )

    companion object {
        val previewMovie = ImmutableSearchResponse(
            id = 0,
            name = "Hello, World!",
            url = "url",
            type = TvType.Movie,
            apiName = "Preview",
            duration = 123.minutes,
            quality = SearchQuality.HD,
            score = Score.from10(4.2),
            year = 1984,
            plot = "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor " +
                    "incididunt ut labore et dolore magna aliqua. Ut enim ad minim veniam, quis " +
                    "nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. " +
                    "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu " +
                    "fugiat nulla pariatur. Excepteur sint occaecat cupidatat non proident, sunt in " +
                    "culpa qui officia deserunt mollit anim id est laborum.",
            watchPosition = ImmutableWatchPosition(position = 42.4.minutes, duration = 123.minutes),
            watchEpisode = ImmutableWatchEpisode(
                episode = 0,
                season = null,
                parentId = 0,
                episodeId = null,
                isFromDownload = false,
            ),
            bookmark = 1,
        )
        val previewTvSeries = ImmutableSearchResponse(
            id = 1,
            name = "Hello, Tv!",
            url = "url",
            type = TvType.TvSeries,
            apiName = "Preview",
            duration = 22.minutes,
            quality = SearchQuality.HD,
            score = Score.from10(9.2),
            year = 1337,
            plot = "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor " +
                    "incididunt ut labore et dolore magna aliqua. Ut enim ad minim veniam, quis " +
                    "nostrud exercitation ullamco laboris nisi ut aliquip ex ea commodo consequat. " +
                    "Duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu " +
                    "fugiat nulla pariatur. Excepteur sint occaecat cupidatat non proident, sunt in " +
                    "culpa qui officia deserunt mollit anim id est laborum.",
            watchPosition = ImmutableWatchPosition(position = 5.4.minutes, duration = 22.minutes),
            watchEpisode = ImmutableWatchEpisode(
                episode = 1,
                season = 2,
                parentId = 1,
                episodeId = 2,
                isFromDownload = false
            ),
            bookmark = 1,
        )

        fun from(response: SearchResponse, id: Int? = null): ImmutableSearchResponse {
            val animeResponse = response as? AnimeSearchResponse
            val tvResponse = response as? TvSeriesSearchResponse
            val liveResponse = response as? LiveSearchResponse
            return ImmutableSearchResponse(
                name = response.name,
                url = response.url,
                apiName = response.apiName,
                type = response.type,
                posterUrl = response.posterUrl,
                posterHeaders = response.posterHeaders?.toPersistentMap() ?: persistentMapOf(),
                id = id, // response.id can be set wrongly by the provider, so we should not rely on it
                quality = response.quality,
                score = response.score,
                year = animeResponse?.year ?: tvResponse?.year,
                dubStatus = animeResponse?.dubStatus?.toPersistentSet() ?: persistentSetOf(),
                episodes = animeResponse?.episodes?.toPersistentMap() ?: tvResponse?.episodes?.let {
                    persistentMapOf(
                        DubStatus.None to it
                    )
                } ?: persistentMapOf(),
                language = liveResponse?.lang)
        }

        private fun getLoadResponseIdFromUrl(url: String, apiName: String): Int {
            return url.replace(getApiFromNameNull(apiName)?.mainUrl ?: "", "").replace("/", "")
                .hashCode()
        }

        fun from(response: LoadResponse): ImmutableSearchResponse {
            return ImmutableSearchResponse(
                name = response.name,
                url = response.url,
                apiName = response.apiName,
                id = getLoadResponseIdFromUrl(response.uniqueUrl, response.apiName),
                year = response.year,
                plot = response.plot,
                duration = response.duration?.minutes,
                comingSoon = response.comingSoon,
                logoUrl = response.logoUrl,
                contentRating = response.contentRating,
                score = response.score,
                posterUrl = response.posterUrl,
                backgroundPosterUrl = response.backgroundPosterUrl,
                posterHeaders = response.posterHeaders?.toPersistentMap() ?: persistentMapOf(),
                tags = response.tags?.toPersistentList() ?: persistentListOf(),
                actors = response.actors?.toPersistentList() ?: persistentListOf(),
                type = response.type,
                recommendations = response.recommendations?.map { from(it) }?.toPersistentList()
                    ?: persistentListOf(),
                syncData = response.syncData.toPersistentMap(),
            )
        }
    }
}

@Immutable
data class ImmutableHomePageList(
    /** Unique order of the item */
    val order: Int,
    /** Unique name */
    val name: String,
    /** Unique identifier */
    override val uuid: Uuid = Uuid.random(),
    val isEnabled: Boolean = true,
    val page: Int,
    val hasNext: Boolean,
    val isLoading: Boolean,
    val isHorizontalImages: Boolean,
    val items: PersistentList<ImmutableSearchResponse>,
    val apiName: String,
) : UniqueItem


private fun buildImageRequest(
    context: PlatformContext,
    url: String?,
    headers: Map<String, String>,
    size: coil3.size.Size?
): ImageRequest? {
    if (url.isNullOrBlank()) {
        return null
    }

    val uri = url.toUri()

    /**
     * Only accept http(s) images, therefore we require that correct scheme and authority (domain)
     *
     * This is to avoid both security issues, and logging for invalid URLs
     * */
    if (uri.scheme != "http" && uri.scheme != "https") {
        return null
    }
    if (uri.authority.isNullOrBlank()) {
        return null
    }
    return ImageRequest.Builder(context).data(url)
        .httpHeaders(NetworkHeaders.Builder().also { headerBuilder ->
            headerBuilder["User-Agent"] = USER_AGENT
            headers.forEach { (key, value) ->
                headerBuilder[key] = value
            }
        }.build()).let { builder ->
            if (size != null) {
                builder.size(size)
            } else {
                builder
            }
        }.crossfade(true).build()
}