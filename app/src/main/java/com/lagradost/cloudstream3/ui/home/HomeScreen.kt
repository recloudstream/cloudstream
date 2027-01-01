package com.lagradost.cloudstream3.ui.home

import android.annotation.SuppressLint
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.APIHolder.unixTimeMS
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.openBrowser
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.throwAbleToResource
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.syncproviders.AccountManager
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup.handleDownloadClick
import com.lagradost.cloudstream3.ui.download.DownloadClickEvent
import com.lagradost.cloudstream3.ui.home.AndroidRepository.noPluginsFound
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.result.START_ACTION_LOAD_EP
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen.AccountPin
import com.lagradost.cloudstream3.ui.settings.SettingsProvidersScreen.toStringRes
import com.lagradost.cloudstream3.ui.settings.extensions.ExtensionsScreen.contentTypes
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE_BACKUP
import com.lagradost.cloudstream3.utils.DataStoreHelper.BookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.RESULT_RESUME_WATCHING
import com.lagradost.cloudstream3.utils.RESULT_WATCH_STATE
import com.lagradost.cloudstream3.utils.RESULT_WATCH_STATE_DATA
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.Colors
import com.lagradost.cloudstream4.compose.DotsIndicator
import com.lagradost.cloudstream4.compose.EMULATOR
import com.lagradost.cloudstream4.compose.FOCUS_EXTRA_WIDTH
import com.lagradost.cloudstream4.compose.FocusButton
import com.lagradost.cloudstream4.compose.FocusIconButton
import com.lagradost.cloudstream4.compose.HORIZONTAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.HorizontalTab
import com.lagradost.cloudstream4.compose.ImmutableHomePageList
import com.lagradost.cloudstream4.compose.ImmutableSearchResponse
import com.lagradost.cloudstream4.compose.ImmutableWatchEpisode
import com.lagradost.cloudstream4.compose.ImmutableWatchPosition
import com.lagradost.cloudstream4.compose.IsScrolling
import com.lagradost.cloudstream4.compose.LeftAlignedFocusFollower
import com.lagradost.cloudstream4.compose.LoadingLine
import com.lagradost.cloudstream4.compose.LocalItemConfiguration
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.RoundedShape
import com.lagradost.cloudstream4.compose.Screen
import com.lagradost.cloudstream4.compose.SearchResponseAction
import com.lagradost.cloudstream4.compose.SearchResponseItem
import com.lagradost.cloudstream4.compose.SearchResponseOperation
import com.lagradost.cloudstream4.compose.SingleSelectDialog
import com.lagradost.cloudstream4.compose.TINY_SIZE
import com.lagradost.cloudstream4.compose.TV
import com.lagradost.cloudstream4.compose.VERTICAL_ASPECT_RATIO
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.WhiteFilterChip
import com.lagradost.cloudstream4.compose.calculateImageSize
import com.lagradost.cloudstream4.compose.fadedOutline
import com.lagradost.cloudstream4.compose.focusOutline
import com.lagradost.cloudstream4.compose.gradientEffect
import com.lagradost.cloudstream4.compose.grayColor
import com.lagradost.cloudstream4.compose.html
import com.lagradost.cloudstream4.compose.isLayout
import com.lagradost.cloudstream4.compose.loading
import com.lagradost.cloudstream4.compose.posterAspectRatio
import com.lagradost.cloudstream4.compose.posterWidth
import com.lagradost.cloudstream4.compose.rounded
import com.lagradost.cloudstream4.compose.shimmerColor
import com.lagradost.cloudstream4.compose.whiteColor
import com.lagradost.cloudstream4.compose.whiteOutline
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.no_results_found
import com.lagradost.cloudstream4.generated.resources.poster
import com.lagradost.cloudstream4.rememberAccountData
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.rememberDatabase
import com.lagradost.cloudstream4.state.ObserveEffect
import com.lagradost.cloudstream4.state.SearchableData
import com.lagradost.cloudstream4.state.SearchableDataState
import com.lagradost.cloudstream4.state.edit
import com.lagradost.cloudstream4.state.sortByInt
import com.lagradost.cloudstream4.state.sortByUuid
import com.lagradost.cloudstream4.theme.CloudStreamPreviewTheme
import com.lagradost.cloudstream4.viewmodels.DerivedMainAPIState
import com.lagradost.cloudstream4.viewmodels.FilterMainPageAPI
import com.lagradost.cloudstream4.viewmodels.HomeAction
import com.lagradost.cloudstream4.viewmodels.HomeEffect
import com.lagradost.cloudstream4.viewmodels.HomeState
import com.lagradost.cloudstream4.viewmodels.HomeViewModel
import com.lagradost.cloudstream4.viewmodels.ImmutableAPI
import com.lagradost.cloudstream4.viewmodels.ImmutableBookmarkSet
import com.lagradost.cloudstream4.viewmodels.ImmutableHero
import com.lagradost.cloudstream4.viewmodels.ImmutableResponsePopup
import com.lagradost.cloudstream4.viewmodels.PlatformAccountRepository
import com.lagradost.cloudstream4.viewmodels.PlatformRepository
import com.lagradost.cloudstream4.viewmodels.SelectAPIDialog
import com.lagradost.cloudstream4.viewmodels.SortByPin
import com.mihon.material.padding
import com.mihon.presentation.secondaryItemAlpha
import com.mihon.presentation.settings.collectAsState
import com.mihon.presentation.settings.widget.SwitchPreferenceWidget
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

/**
 * To make it easier to handle the ContinueWatching state,
 * we use this as a global flow with some ugly backwards compatibility
 * */
object ContinueWatching : PlatformAccountRepository {
    fun notifyChanged(account: Int, id: Int) {
        val newValue = get(account, id)
        flow.update { flowValue ->
            flowValue.edit(account) {
                if (newValue == null) {
                    removing(id)
                } else {
                    putting(id, newValue)
                }
            }
        }
    }

    fun get(account: Int, id: Int): ImmutableSearchResponse? {
        val folder = "$account/$RESULT_RESUME_WATCHING"

        val resume = getKey<DownloadObjects.ResumeWatching>(
            folder,
            id.toString(),
        ) ?: return null

        val headerCache = getKey<DownloadObjects.DownloadHeaderCached>(
            DOWNLOAD_HEADER_CACHE, resume.parentId.toString()
        )

        val data = if (headerCache == null) {
            // We store resume watching data in download header cache
            // Because downloads automatically pruned outdated download headers we
            // removed resume watching data. We should restore the data for affected users.
            val oldData = getKey<DownloadObjects.DownloadHeaderCached>(
                DOWNLOAD_HEADER_CACHE_BACKUP, resume.parentId.toString()
            ) ?: return null
            // Restore data
            setKey(DOWNLOAD_HEADER_CACHE, resume.parentId.toString(), oldData)
            oldData
        } else {
            headerCache
        }

        val watchPos = getViewPos(resume.episodeId)

        return ImmutableSearchResponse(
            name = data.name,
            apiName = data.apiName,
            type = data.type,
            url = data.url,
            id = id,
            posterUrl = data.poster,
            updateTime = resume.updateTime,
            watchPosition = watchPos?.let { posDur ->
                ImmutableWatchPosition(
                    position = posDur.position.milliseconds,
                    duration = posDur.duration.milliseconds,
                )
            },
            watchEpisode = ImmutableWatchEpisode(
                episode = resume.episode,
                season = resume.season,
                parentId = resume.parentId,
                episodeId = resume.episodeId,
                isFromDownload = resume.isFromDownload
            )
        )
    }

    override fun set(account: Int, id: Int, value: ImmutableSearchResponse?) {
        val folder = "$account/$RESULT_RESUME_WATCHING"
        if (value == null) {
            removeKey(folder, id.toString())
            flow.update { flowValue ->
                flowValue.edit(account) {
                    removing(id)
                }
            }
            return
        }
        val watchEpisode = value.watchEpisode ?: return
        val newUpdateTime = unixTimeMS
        setKey(
            folder,
            id.toString(),
            DownloadObjects.ResumeWatching(
                parentId = watchEpisode.parentId,
                episode = watchEpisode.episode,
                episodeId = watchEpisode.episodeId,
                season = watchEpisode.season,
                updateTime = unixTimeMS,
                isFromDownload = watchEpisode.isFromDownload,
            )
        )
        flow.update { flowValue ->
            flowValue.edit(account) {
                putting(id, value.copy(updateTime = newUpdateTime))
            }
        }
    }

    override suspend fun notifyLoadAccount(account: Int) {
        val newData = sync(account)
        flow.update { value ->
            value.putting(account, newData)
        }
    }

    override val flow: MutableStateFlow<PersistentMap<Int, PersistentMap<Int, ImmutableSearchResponse>>> =
        MutableStateFlow(persistentMapOf())

    fun sync(account: Int): PersistentMap<Int, ImmutableSearchResponse> {
        val folder = "$account/$RESULT_RESUME_WATCHING/"
        val keys = getKeys(folder) ?: return persistentMapOf()
        return keys.mapNotNull { key ->
            val id = key.removePrefix(folder).toIntOrNull() ?: return@mapNotNull null
            id to (get(account, id) ?: return@mapNotNull null)
        }.toMap().toPersistentMap()
    }
}

object Bookmarks : PlatformAccountRepository {
    fun get(account: Int, id: Int): ImmutableSearchResponse? {
        val watchState = WatchType.fromInternalId(
            getKey<Int>(
                "$account/$RESULT_WATCH_STATE",
                id.toString(),
                null,
            )
        )
        if (watchState == WatchType.NONE) {
            return null
        }
        val response =
            getKey<BookmarkedData>("$account/$RESULT_WATCH_STATE_DATA", id.toString())
                ?: return null
        return ImmutableSearchResponse(
            name = response.name,
            url = response.url,
            apiName = response.apiName,
            type = response.type,
            year = response.year,
            posterUrl = response.posterUrl,
            posterHeaders = response.posterHeaders?.toPersistentMap()
                ?: persistentMapOf(),
            id = id,
            quality = response.quality,
            score = response.score,
            addedTime = response.bookmarkedTime,
            updateTime = response.latestUpdatedTime,
            tags = response.tags?.toPersistentList() ?: persistentListOf(),
            plot = response.plot,
            syncData = response.syncData?.toPersistentMap() ?: persistentMapOf(),
            bookmark = watchState.internalId
        )
    }

    fun sync(account: Int): PersistentMap<Int, ImmutableSearchResponse> {
        val folder = "$account/$RESULT_WATCH_STATE/"
        val keys = getKeys(folder) ?: return persistentMapOf()
        return keys.mapNotNull { key ->
            val id = key.removePrefix(folder).toIntOrNull() ?: return@mapNotNull null
            id to (get(account, id) ?: return@mapNotNull null)
        }.toMap().toPersistentMap()
    }

    override val flow: MutableStateFlow<PersistentMap<Int, PersistentMap<Int, ImmutableSearchResponse>>> =
        MutableStateFlow(persistentMapOf())

    override fun set(
        account: Int,
        id: Int,
        value: ImmutableSearchResponse?
    ) {
        val folder = "$account/$RESULT_WATCH_STATE_DATA"
        val stateFolder = "$account/$RESULT_WATCH_STATE"
        if (value?.bookmark == null || value.bookmark == WatchType.NONE.internalId) {
            removeKey(folder, id.toString())
            removeKey(stateFolder, id.toString())
            flow.update { flowValue ->
                flowValue.edit(account) {
                    removing(id)
                }
            }
        } else {
            setKey(
                stateFolder,
                id.toString(),
                value.bookmark!!,
            )
            val latestUpdatedTime = unixTimeMS
            val bookmarkedTime = value.addedTime ?: unixTimeMS
            setKey(
                folder, id.toString(),
                BookmarkedData(
                    bookmarkedTime = bookmarkedTime,
                    id = id,
                    latestUpdatedTime = latestUpdatedTime,
                    name = value.name,
                    url = value.url,
                    apiName = value.apiName,
                    type = value.type,
                    posterUrl = value.posterUrl,
                    posterHeaders = value.posterHeaders,
                    year = value.year,
                    syncData = value.syncData,
                    plot = value.plot,
                    tags = value.tags,
                    score = value.score
                )
            )

            flow.update { flowValue ->
                flowValue.edit(account) {
                    putting(
                        id,
                        value.copy(addedTime = bookmarkedTime, updateTime = latestUpdatedTime)
                    )
                }
            }
        }

        AccountManager.localListApi.requireLibraryRefresh = true
    }

    override suspend fun notifyLoadAccount(account: Int) {
        val newData = sync(account)
        flow.update { value ->
            val oldItems = value[account] ?: persistentMapOf()

            /** Keep old Uuid's */
            val newItems = newData.mutate { edit ->
                for ((key, response) in edit) {
                    edit[key] = response.copy(uuid = oldItems[key]?.uuid ?: response.uuid)
                }
            }
            value.putting(account, newItems)
        }
    }
}

object AndroidRepository : PlatformRepository {
    private val waitForLoad = Channel<Unit>(
        capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override val reloadHomepage: Channel<Unit> = Channel(
        capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val noPluginsFound = mutableStateOf(false)

    init {
        MainActivity.afterPluginsLoadedEvent += { forceReload ->
            waitForLoad.trySend(Unit)
            if (forceReload) {
                reloadHomepage.trySend(Unit)
            }
            noPluginsFound.value = APIHolder.apis.isEmpty()
        }
        MainActivity.mainPluginsLoadedEvent += {
            waitForLoad.trySend(Unit)
            noPluginsFound.value = APIHolder.apis.isEmpty()
        }
        noPluginsFound.value = APIHolder.apis.isEmpty()
    }

    override suspend fun getApi(name: String): MainAPI? {
        val api = getApiFromNameNull(name)
        if (api != null) {
            return api
        }

        /** Use the waitForLoad channel as a condition variable, to check when loadedOnlinePlugins */
        while (!PluginManager.loadedOnlinePlugins && !PluginManager.isSafeMode()) {
            waitForLoad.receive()
            val api = getApiFromNameNull(name)
            if (api != null) {
                return api
            }
        }

        return getApiFromNameNull(name)
    }

    override val continueWatching = ContinueWatching
    override val bookmarks = Bookmarks
}

@Suppress("unused")
@SuppressLint("unused")
@Composable
@PreviewLightDark
fun Preview() {
    CloudStreamPreviewTheme {
        Surface {
            val selectAPIDialog = SelectAPIDialog(
                data = SearchableDataState.from(
                    state = DerivedMainAPIState.zero,
                    data = listOf(
                        ImmutableAPI(
                            name = "movie api",
                            language = "en",
                            supportedTypes = persistentSetOf(TvType.Movie),
                            isPinned = true,
                            hasMainPage = true,
                        ), ImmutableAPI(
                            name = "series api",
                            language = "en",
                            supportedTypes = persistentSetOf(TvType.TvSeries),
                            isPinned = false,
                            hasMainPage = true,
                        )
                    ).associateBy { it.uuid }.toPersistentMap(),
                    sortedBy = SortByPin,
                    filteredBy = null,
                ), filter = FilterMainPageAPI(TvType.entries.toPersistentSet())
            )

            val popup = ImmutableResponsePopup(
                response = ImmutableSearchResponse.previewTvSeries.copy(
                    watchEpisode = null,
                    watchPosition = null
                ),
                isLoading = true,
                error = null
            )

            /*HomeScreen.TvHeroRow(
                row = SearchableData.from(
                    data = persistentMapOf(Uuid.random() to ImmutableHero(response = ImmutableSearchResponse.preview)),
                    sortedBy = sortByUuid { it.uuid }), onAction = {})*/
            HomeScreen.Content(
                state = HomeState(
                    selectAPIDialog = null,
                    //error = Throwable(),
                    accountIndex = 0,
                    isLoading = false,
                    bookmarks = persistentMapOf(
                        0 to SearchableDataState.from(
                            data = persistentMapOf(1 to ImmutableSearchResponse.previewMovie),
                            sortedBy = sortByUuid { it.uuid },
                            state = ImmutableBookmarkSet.zero
                        )
                    ),
                    popup = null,
                    hero = SearchableData.from(
                        sortedBy = sortByUuid { it.uuid }, data = persistentMapOf(
                            ImmutableSearchResponse.previewMovie.uuid to ImmutableHero(
                                isLoading = false,
                                hasLoaded = true,
                                response = ImmutableSearchResponse.previewMovie
                            )
                        )
                    ),
                    rows = SearchableData.from(
                        sortedBy = sortByInt { it.order }, data = persistentMapOf(
                            "Row 1" to ImmutableHomePageList(
                                order = 0,
                                name = "Row 1",
                                page = 1,
                                hasNext = false,
                                isLoading = false,
                                isHorizontalImages = true,
                                apiName = "",
                                items = persistentListOf(
                                    ImmutableSearchResponse.previewMovie,
                                    ImmutableSearchResponse.previewTvSeries
                                )
                            )
                        )
                    ),
                    continueWatching =
                        persistentMapOf(
                            0 to SearchableData.from(
                                data = persistentMapOf(
                                    1 to ImmutableSearchResponse.previewMovie,
                                    2 to ImmutableSearchResponse.previewTvSeries
                                ),
                                sortedBy = sortByUuid { it.uuid },
                            )
                        ),
                ), onAction = {})
        }
    }
}

object HomeScreen : Screen {
    @Composable
    fun translation(status: DubStatus, episodes: Int?): String {
        val dubText = stringResource(
            when (status) {
                DubStatus.None -> throw IllegalArgumentException()
                DubStatus.Dubbed -> R.string.app_dubbed_text
                DubStatus.Subbed -> R.string.app_subbed_text
            }
        )
        return if (episodes != null) {
            stringResource(R.string.app_dub_sub_episode_text_format, dubText, episodes)
        } else {
            dubText
        }
    }

    /*// TODO actually fix
    private val reloadCount = MutableStateFlow(0)

    init {
        MainActivity.afterPluginsLoadedEvent += { reload ->
            if (reload) {
                reloadCount.update { value -> value + 1 }
            }
        }
    }

    @Composable
    fun HandleReload(onAction: (HomeAction) -> Unit) {
        val reloaded by reloadCount.collectAsState()
        LaunchedEffect(reloaded) {
            if (reloaded > 0) {
                onAction(HomeAction.Reload)
            }
        }
    }*/

    /*object TestPlugin : BasePlugin() {
        val api = object : TmdbProvider() {
            override var name = "TMDB"
            override val useMetaLoadResponse = true
        }

        override fun load() {
            registerMainAPI(api)
        }
    }*/

    @Composable
    override fun Content() {
        val db = rememberDatabase()
        val homeViewModel = viewModel {
            HomeViewModel(
                repository = AndroidRepository, db = db
            )
        }
        //HandleReload(homeViewModel::onAction)
        val state by homeViewModel.state.collectAsState()
        ObserveEffect(homeViewModel.effect) { effect ->
            when (effect) {
                is HomeEffect.Error -> {

                }

                is HomeEffect.ResultEffect -> {
                    val response = effect.data.response
                    when (effect.data.operation) {
                        SearchResponseOperation.OpenInBrowser -> {
                            openBrowser(response.url)
                        }

                        SearchResponseOperation.Open -> {
                            loadResult(response.url, response.apiName, response.name)
                        }

                        SearchResponseOperation.Play -> {
                            val watchEpisode = response.watchEpisode
                            val episodeId = watchEpisode?.episodeId
                            if (episodeId != null) {
                                if (watchEpisode.isFromDownload) {
                                    handleDownloadClick(
                                        DownloadClickEvent(
                                            DOWNLOAD_ACTION_PLAY_FILE,
                                            DownloadObjects.DownloadEpisodeCached(
                                                name = response.name,
                                                poster = response.posterUrl,
                                                episode = watchEpisode.episode ?: 0,
                                                season = watchEpisode.season,
                                                id = episodeId,
                                                parentId = watchEpisode.parentId,
                                                score = null,
                                                description = null,
                                                cacheTime = System.currentTimeMillis(),
                                            )
                                        )
                                    )
                                } else {
                                    loadResult(
                                        response.url,
                                        response.apiName,
                                        response.name,
                                        START_ACTION_LOAD_EP,
                                        episodeId
                                    )
                                }
                            } else {
                                loadResult(
                                    response.url,
                                    response.apiName,
                                    response.name,
                                    START_ACTION_RESUME_LATEST
                                )
                            }
                        }

                        else -> {}
                    }
                }
            }
        }

        /*
        LaunchedEffect(Unit) {
            TestPlugin.load()
        }
        */
        Content(state = state, onAction = homeViewModel::onAction)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun ResponsePopup(popup: ImmutableResponsePopup, onAction: (HomeAction) -> Unit) {
        if (isLayout(TV or EMULATOR)) {
            Dialog(
                properties = DialogProperties(usePlatformDefaultWidth = false),
                onDismissRequest = {
                    onAction(HomeAction.DismissDialog)
                },
                content = {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier
                                .sizeIn(minWidth = 400.dp, maxWidth = 400.dp)
                                .padding(
                                    MaterialTheme.padding.medium
                                ),
                            shape = AlertDialogDefaults.shape,
                        ) {
                            ResponsePopupContent(
                                state = popup,
                                onAction = onAction,
                                onDismissRequest = {
                                    onAction(HomeAction.DismissDialog)
                                })
                        }
                    }
                }
            )
        } else {
            val sheetState = rememberBottomSheetState(SheetValue.Hidden)
            ModalBottomSheet(
                onDismissRequest = {
                    onAction(HomeAction.DismissDialog)
                },
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                dragHandle = {},
                sheetState = sheetState,
            ) {
                val scope = rememberCoroutineScope()
                ResponsePopupContent(state = popup, onAction = onAction, onDismissRequest = {
                    scope.launch {
                        sheetState.hide()
                        onAction(HomeAction.DismissDialog)
                    }
                })
            }
        }
    }

    @Composable
    fun IconTextButton(
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
        icon: Painter,
        text: String,
        loading: Boolean = false,
    ) {
        var hasFocus by remember { mutableStateOf(false) }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .rounded()
                .let { modifier ->
                    if (hasFocus) {
                        modifier.background(MaterialTheme.colorScheme.onBackground)
                    } else {
                        modifier
                    }
                }
                .onFocusChanged { newFocus ->
                    hasFocus = newFocus.hasFocus
                }
                .clickable(
                    onClick = onClick,
                )
                .padding(horizontal = MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tint = if (hasFocus) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.onBackground
            }
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .padding(2.dp),
                    color = tint,
                    strokeWidth = 3.0.dp
                )
            } else {
                Icon(painter = icon, contentDescription = null, tint = tint)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = tint,
                modifier = Modifier.padding(MaterialTheme.padding.medium)
            )
        }
    }

    @Composable
    fun ResponsePopupLoading() {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(MaterialTheme.padding.large))
            Row(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.large),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)
            ) {
                Box(
                    modifier = Modifier
                        .width(width = 50.dp)
                        .height(height = 75.dp)
                        .loading()
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(
                        space = MaterialTheme.padding.medium,
                        alignment = Alignment.CenterVertically
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 75.dp)
                        .rounded()
                        .padding(MaterialTheme.padding.small),
                ) {
                    LoadingLine(0.4f)
                    LoadingLine(0.7f)
                }
            }
            Spacer(Modifier.height(MaterialTheme.padding.large))
            Column(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.large),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium)
            ) {
                LoadingLine()
                LoadingLine()
                LoadingLine()
                LoadingLine(0.7f)

                for (i in 0..2) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(35.dp)
                            .loading()
                    )
                }
            }

            if (isLayout(TV or EMULATOR)) {
                Spacer(Modifier.height(MaterialTheme.padding.large))
            }
        }
    }

    @Composable
    fun ResponsePopupContent(
        state: ImmutableResponsePopup,
        onAction: (HomeAction) -> Unit,
        onDismissRequest: () -> Unit
    ) {
        val response = state.response

        if (state.isLoading) {
            ResponsePopupLoading()
            return
        }

        var descriptionDialogShown by remember { mutableStateOf(false) }
        val plot = response.plot
        if (descriptionDialogShown && plot != null) {
            AlertDialog(
                containerColor = MaterialTheme.colorScheme.background,
                properties = DialogProperties(usePlatformDefaultWidth = false),
                onDismissRequest = {
                    descriptionDialogShown = false
                },
                title = {
                    Text(text = response.name)
                },
                text = {
                    Text(
                        color = MaterialTheme.colorScheme.onBackground,
                        text = plot.html(),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    )
                },
                confirmButton = {},
                dismissButton = {})
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(MaterialTheme.padding.large))
            Row(
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.large),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)
            ) {
                val error = org.jetbrains.compose.resources.painterResource(Res.drawable.poster)
                AsyncImage(
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(width = 50.dp)
                        .height(height = 75.dp)
                        .rounded()
                        .let { modifier ->
                            if (isLayout(TV)) {
                                modifier
                            } else {
                                modifier.clickable {
                                    onAction(
                                        HomeAction.ResultAction(
                                            SearchResponseAction(
                                                response = state.response,
                                                operation = SearchResponseOperation.Open
                                            )
                                        )
                                    )
                                    onDismissRequest()
                                }
                            }
                        },
                    fallback = error,
                    error = error,
                    model = response.imageRequest(),
                    contentDescription = stringResource(R.string.poster_image),
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(
                        space = MaterialTheme.padding.extraSmall,
                        alignment = Alignment.CenterVertically
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 75.dp)
                        .rounded()
                        .let { modifier ->
                            if (isLayout(TV)) {
                                modifier
                            } else {
                                modifier.clickable(onClick = {
                                    onAction(
                                        HomeAction.ResultAction(
                                            SearchResponseAction(
                                                response = state.response,
                                                operation = SearchResponseOperation.Open
                                            )
                                        )
                                    )
                                    onDismissRequest()
                                })
                            }
                        }
                        .padding(MaterialTheme.padding.small),
                ) {
                    Text(
                        text = response.name,
                        style = MaterialTheme.typography.titleMedium,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 2
                    )

                    FlowRow(
                        itemVerticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            space = MaterialTheme.padding.small
                        ),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        maxLines = 1,
                    ) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            val contentRating = response.contentRating
                            val tvType = response.type

                            if (contentRating != null) {
                                Text(
                                    text = contentRating,
                                    modifier = Modifier
                                        .rounded()
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(
                                            vertical = MaterialTheme.padding.extraSmall,
                                            horizontal = MaterialTheme.padding.small
                                        )
                                )
                            }

                            if (tvType != null) {
                                Text(text = stringResource(tvType.toStringRes()))
                            }
                            if (state.response.year != null) {
                                Text(text = state.response.year.toString())
                            }

                            StarText(state.response.score)
                        }
                    }

                    /*if (!response.synopsis.isNullOrBlank()) {
                        Text(
                            text = response.synopsis.html(),
                            style = MaterialTheme.typography.bodyMedium,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }*/
                }
            }
            Spacer(Modifier.height(MaterialTheme.padding.small))

            val modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium)
            if (!plot.isNullOrBlank()) {
                Text(
                    text = plot.html(),
                    modifier = Modifier
                        .padding(
                            horizontal = MaterialTheme.padding.medium,
                        )
                        .rounded()
                        .focusOutline()
                        .clickable {
                            descriptionDialogShown = true
                        }
                        .padding(MaterialTheme.padding.small),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val bookmark = state.response.bookmark
            if (bookmark != null) {
                var isBookmarkShown by remember { mutableStateOf(false) }

                val isNone = bookmark !in 0..4
                IconTextButton(
                    modifier = modifier,
                    onClick = {
                        isBookmarkShown = true
                        /*onAction(
                            HomeAction.ResultAction(
                                SearchResponseAction(
                                    response = state.response,
                                    operation = SearchResponseOperation.Open
                                )
                            )
                        )*/
                    },
                    icon = painterResource(if (isNone) R.drawable.bookmark_add else R.drawable.bookmark_added),
                    text = stringResource(
                        if (isNone) R.string.action_add_to_bookmarks else bookmarkString(
                            bookmark
                        )
                    ),
                )
                if (isBookmarkShown) {
                    SingleSelectDialog(
                        dismiss = { isBookmarkShown = false },
                        title = stringResource(R.string.action_add_to_bookmarks),
                        entries =
                            listOf(
                                WatchType.WATCHING,
                                WatchType.COMPLETED,
                                WatchType.ONHOLD,
                                WatchType.DROPPED,
                                WatchType.PLANTOWATCH,
                                WatchType.NONE
                            ).associate {
                                it.internalId to stringResource(bookmarkString(it.internalId))
                            },
                        selectedKey = bookmark,
                        confirm = { key ->
                            onAction(HomeAction.SetBookmark(response = response.copy(bookmark = key)))
                            isBookmarkShown = false
                        },
                        confirmText = stringResource(R.string.ok),
                        dismissText = stringResource(R.string.cancel),
                    )
                }
            }

            /*if (!response.synopsis.isNullOrBlank()) {
                IconTextButton2(
                    modifier = modifier,
                    onClick = {
                        descriptionDialogShown = true
                    },
                    icon = painterResource(R.drawable.description),
                    text = stringResource(R.string.synopsis),
                )
            }*/

            val watchEpisode = state.response.watchEpisode
            val (icon, text) = if (watchEpisode != null) {
                val text = seasonName(
                    episode = watchEpisode.episode,
                    season = watchEpisode.season
                )
                    ?: response.watchPosition?.let { watchPosition ->
                        (watchPosition.duration - watchPosition.position).toComponents { hours, minutes, _, _ ->
                            if (hours > 0) {
                                stringResource(
                                    R.string.next_episode_time_hour_format,
                                    hours,
                                    minutes
                                )
                            } else if (minutes > 0) {
                                stringResource(
                                    R.string.next_episode_time_min_format,
                                    hours,
                                    minutes
                                )
                            } else {
                                null
                            }
                        }
                    }
                if (text != null) {
                    R.drawable.play_circle to text
                } else {
                    R.drawable.play_circle to stringResource(R.string.home_play)
                }
            } else {
                R.drawable.play_circle to stringResource(R.string.home_play)
            }

            IconTextButton(
                modifier = modifier,
                onClick = {
                    onAction(
                        HomeAction.ResultAction(
                            SearchResponseAction(
                                response = state.response,
                                operation = SearchResponseOperation.Play
                            )
                        )
                    )
                    onDismissRequest()
                },
                icon = painterResource(icon),
                text = text,
            )

            if (watchEpisode != null) {
                IconTextButton(
                    modifier = modifier,
                    onClick = {
                        onAction(HomeAction.RemoveWatching(state.response))
                        onDismissRequest()
                    },
                    icon = painterResource(R.drawable.cancel),
                    text = stringResource(R.string.action_remove_from_watched),
                )
            }

            val focusRequester = remember { FocusRequester() }

            IconTextButton(
                modifier = modifier.focusRequester(focusRequester),
                onClick = {
                    onAction(
                        HomeAction.ResultAction(
                            SearchResponseAction(
                                response = state.response,
                                operation = SearchResponseOperation.Open
                            )
                        )
                    )
                    onDismissRequest()
                },
                icon = painterResource(R.drawable.info),
                text = stringResource(R.string.home_more_info),
            )
            if (isLayout(TV or EMULATOR)) {
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
                Spacer(Modifier.height(MaterialTheme.padding.large))
            }

            /*IconTextButton(
                modifier = modifier,
                onClick = {
                    onAction(
                        ResultPageAction.ResultAction(
                            SearchResponseAction(
                                response = response,
                                operation = SearchResponseOperation.Stream
                            )
                        )
                    )
                },
                icon = painterResource(R.drawable.play_circle),
                text = if (response.isImported) stringResource(R.string.read) else stringResource(
                    R.string.stream_read
                ),
                loading = response.generating
            )*/
        }
    }


    @Composable
    fun FloatingActionButton(
        state: HomeState,
        expanded: MutableState<Boolean>,
        onAction: (HomeAction) -> Unit
    ) {
        Column(horizontalAlignment = Alignment.End) {
            val settings = rememberAppSettings()
            val randomEnabled by settings.ui.randomButtonEnabled.collectAsState()
            if (randomEnabled && state.hero.data.isNotEmpty()) {
                SmallFloatingActionButton(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                        focusedElevation = 0.dp,
                        hoveredElevation = 0.dp
                    ),
                    content = {
                        Icon(
                            painter = painterResource(R.drawable.shuffle_24px),
                            contentDescription = stringResource(R.string.random_button_settings)
                        )
                    },
                    onClick = {
                        state.hero.data.values.randomOrNull()?.let { hero ->
                            onAction(
                                HomeAction.ResultAction(
                                    SearchResponseAction(
                                        response = hero.response,
                                        operation = SearchResponseOperation.Open
                                    )
                                )
                            )
                        }
                    })
            }

            ExtendedFloatingActionButton(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onBackground,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp
                ),
                expanded = expanded.value,
                text = {
                    Text(state.activeApi ?: "None")
                },
                icon = {
                    Icon(
                        painter = painterResource(R.drawable.extension_24px),
                        contentDescription = stringResource(R.string.extensions)
                    )
                },
                onClick = {
                    onAction(HomeAction.OpenApiDialog)
                })
        }
    }

    @Composable
    fun Content(state: HomeState, onAction: (HomeAction) -> Unit) {

        val fabExpanded = remember { mutableStateOf(true) }

        // Remove bottom inserts because that is already done by bottom bar
        // TODO @WindowInsets fix this when we have converted everything to compose
        val contentWindowInsets =
            ScaffoldDefaults.contentWindowInsets.only(
                WindowInsetsSides.Top + if (isLayout(PHONE)) {
                    WindowInsetsSides.End
                } else {
                    WindowInsetsSides.Horizontal
                }
            )

        com.mihon.material.Scaffold(
            contentWindowInsets = contentWindowInsets,
            floatingActionButton = {
                if (isLayout(PHONE)) {
                    FloatingActionButton(state = state, onAction = onAction, expanded = fabExpanded)
                }
            }
        ) { contentPadding ->
            Box {
                state.selectAPIDialog?.let { dialog ->
                    SelectAPIDialog(
                        dialog = dialog, selectedAPIName = state.activeApi, onAction = onAction
                    )
                }

                val settings = rememberAccountData()
                val lazyListState = rememberLazyListState()
                lazyListState.IsScrolling(up = {
                    fabExpanded.value = true
                }, down = {
                    fabExpanded.value = false
                })

                if (state.errorDialog != null) {
                    val error =
                        state.errorDialog?.let { throwAbleToResource<Nothing>(it) } as? Resource.Failure

                    AlertDialog(
                        properties = DialogProperties(usePlatformDefaultWidth = false),
                        containerColor = MaterialTheme.colorScheme.background,
                        onDismissRequest = {
                            onAction(HomeAction.DismissDialog)
                        },
                        title = {
                            Text(text = state.activeApi ?: stringResource(R.string.error))
                        },
                        text = {
                            Text(
                                text = error?.errorString ?: stringResource(R.string.no_data),
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                textAlign = TextAlign.Center
                            )
                        },
                        confirmButton = {
                            WhiteButton(text = stringResource(R.string.reload_provider)) {
                                onAction(HomeAction.Reload)
                            }
                        },
                        dismissButton = {
                            BlackButton(text = stringResource(R.string.dismiss)) {
                                onAction(HomeAction.DismissDialog)
                            }

                            val openInBrowserUrl = state.activeApiUrl
                            if (error?.isNetworkError == true) {
                                val activity = LocalActivity.current
                                BlackButton(text = stringResource(R.string.go_to_downloads)) {
                                    activity.navigate(R.id.navigation_downloads)
                                }
                            } else if (openInBrowserUrl != null) {
                                BlackButton(text = stringResource(R.string.result_open_in_browser)) {
                                    openBrowser(openInBrowserUrl)
                                }
                            }
                        }
                    )
                }

                LazyColumn(contentPadding = contentPadding, state = lazyListState) {
                    item("header") {
                        if (isLayout(PHONE)) {
                            PhoneHeader(state, onAction = onAction)
                        } else {
                            TvHeader(state, onAction = onAction)
                        }
                    }
                    item("empty state") {
                        /** To help onboard people, we display an extra message if we have a blank screen */
                        if (
                            !state.isLoading
                            && state.activeApi == null
                            && state.continueWatching[state.accountIndex]?.data.isNullOrEmpty()
                            && state.bookmarks[state.accountIndex]?.data.isNullOrEmpty()
                        ) {
                            Text(
                                text = stringResource(
                                    if (noPluginsFound.value) {
                                        R.string.blank_repo_message
                                    } else {
                                        R.string.no_provider_selected
                                    }
                                ),
                                modifier = Modifier
                                    .secondaryItemAlpha()
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    item("hero") {
                        val heroEnabled by settings.home.heroEnabled.collectAsState()
                        if (heroEnabled) {
                            Spacer(Modifier.height(MaterialTheme.padding.medium))
                            if (isLayout(PHONE or EMULATOR)) {
                                if (state.isLoading) {
                                    PhoneHeroLoading()
                                } else {
                                    PhoneHeroRow(row = state.hero, onAction = onAction)
                                }
                            } else {
                                if (state.isLoading) {
                                    TvHeroLoading()
                                } else {
                                    TvHeroRow(row = state.hero, onAction = onAction)
                                }
                            }
                        }
                    }
                    if (!state.isLoading) {
                        item("continue watching") {
                            val continueWatchingEnabled by settings.home.continueWatchingEnabled.collectAsState()
                            val continueWatching = state.continueWatching[state.accountIndex]
                            if (continueWatchingEnabled && continueWatching != null && continueWatching.data.isNotEmpty()) {
                                if (isLayout(PHONE or EMULATOR)) {
                                    PhoneResumeRow(
                                        showTitle = true,
                                        title = stringResource(R.string.continue_watching),
                                        row = continueWatching,
                                        onAction = redirectToPlay(onAction)
                                    )
                                } else {
                                    TvResumeRow(
                                        showTitle = true,
                                        title = stringResource(R.string.continue_watching),
                                        row = continueWatching,
                                        onAction = redirectToPlay(onAction)
                                    )
                                }
                            }
                        }
                        item("bookmarks") {
                            val bookmarksEnabled by settings.home.bookmarksEnabled.collectAsState()
                            val bookmarks = state.bookmarks[state.accountIndex]

                            if (bookmarksEnabled && bookmarks != null && bookmarks.state.visibleOrder.isNotEmpty()) {
                                Spacer(Modifier.height(MaterialTheme.padding.small))
                                val activeInternalId = state.bookmarksActive.firstOrNull() ?: 0
                                if (isLayout(PHONE or EMULATOR)) {
                                    PhoneBookmarkRow(
                                        activeInternalId = activeInternalId,
                                        data = bookmarks,
                                        onAction = onAction
                                    )
                                } else {
                                    TvBookmarkRow(
                                        activeInternalId = activeInternalId,
                                        data = bookmarks,
                                        onAction = onAction
                                    )
                                }
                            }
                        }
                        items(state.rows.sorted, key = { name -> name }) { name ->
                            val row = state.rows[name]!!
                            if (isLayout(PHONE or EMULATOR)) {
                                PhoneSearchRow(row = row, onAction = onAction)
                            } else {
                                TvSearchRow(row = row, onAction = onAction)
                            }
                        }
                    } else {
                        items(10) {
                            TvLoadingRow()
                        }
                    }
                }

                state.popup?.let { popup ->
                    ResponsePopup(popup = popup, onAction = onAction)
                }
            }
        }
    }

    @Composable
    fun TvHeroLoading() {
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            modifier = Modifier.padding(
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.medium,
                bottom = MaterialTheme.padding.medium
            )
        ) {
            Box(
                modifier = Modifier
                    .height(200.dp)
                    .fillMaxWidth()
                    .loading()
                    .fadedOutline()
            )
            //LoadingLine(0.7f)
        }
    }

    @Composable
    fun PhoneHeroLoading() {
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            modifier = Modifier.padding(
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.medium,
                bottom = MaterialTheme.padding.medium
            )
        ) {
            val isHorizontal =
                LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            Box(
                modifier = Modifier
                    .aspectRatio(aspectRatioPhoneHero(isHorizontal))
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .loading()
                    .fadedOutline()
            )
            Spacer(modifier = Modifier.height(MaterialTheme.padding.extraSmall))
            LoadingLine(0.7f)
            LoadingLine()
            LoadingLine()
            LoadingLine(0.4f)
        }
    }

    fun aspectRatioPhoneHero(isHorizontal: Boolean) = if (isHorizontal) {
        HORIZONTAL_ASPECT_RATIO * 1.5f
    } else {
        VERTICAL_ASPECT_RATIO * 1.1f
    }

    @Composable
    fun PhoneHeroRow(row: SearchableData<Uuid, ImmutableHero>, onAction: (HomeAction) -> Unit) {
        if (row.sorted.isEmpty()) {
            return
        }

        val pagerState = rememberPagerState(initialPage = 0) { row.sorted.size }

        /** Preload prev and next */
        SideEffect(pagerState.currentPage) {
            for (index in pagerState.currentPage - 1..pagerState.currentPage + 1) {
                val uuid = row.sorted.getOrNull(index) ?: continue
                onAction(HomeAction.SelectHero(uuid))
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium)
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .semantics { role = Role.Carousel }
                        .fillMaxWidth()
                        .rounded()
                        .fadedOutline()
                        .focusOutline(),
                ) { page ->
                    val uuid = row.sorted[page]
                    val hero = row[uuid]!!
                    val interactionSource = remember { MutableInteractionSource() }
                    val isHorizontal =
                        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                    Box(contentAlignment = Alignment.BottomCenter) {
                        val errorPainter = ColorPainter(Color.Transparent)
                        AsyncImage(
                            model = when {
                                hero.isLoading -> {
                                    null
                                }

                                else -> {
                                    /** We use backgroundImageRequest to avoid having a double poster */
                                    hero.response.backgroundImageRequest()
                                }
                            },
                            error = errorPainter,
                            fallback = errorPainter,
                            contentDescription = hero.response.name,
                            contentScale = ContentScale.Crop,
                            clipToBounds = true,
                            alignment = Alignment.TopCenter,// BiasAlignment(0f, -0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspectRatioPhoneHero(isHorizontal))
                                .background(MaterialTheme.colorScheme.background)
                                /** This is semi transparent,
                                 * so we actually cant remove
                                 * MaterialTheme.colorScheme.background here */
                                .background(grayColor)
                                .let { modifier ->
                                    if (hero.isLoading) {
                                        modifier.gradientEffect(shimmerColor)
                                    } else {
                                        modifier
                                    }
                                }
                                .combinedClickable(
                                    onClickLabel = stringResource(R.string.home_more_info),
                                    role = Role.Image,
                                    interactionSource = interactionSource,
                                    onClick = {
                                        onAction(
                                            HomeAction.ResultAction(
                                                data = SearchResponseAction(
                                                    response = hero.response,
                                                    operation = SearchResponseOperation.Open
                                                )
                                            )
                                        )
                                    },
                                    onLongClick = {
                                        onAction(
                                            HomeAction.ResultAction(
                                                data = SearchResponseAction(
                                                    response = hero.response,
                                                    operation = SearchResponseOperation.Metadata
                                                )
                                            )
                                        )
                                    }
                                )
                                .graphicsLayer {
                                    val horizontalOffset =
                                        (pagerState.currentPage - page + pagerState.currentPageOffsetFraction) *
                                                size.width * 0.5f

                                    if (horizontalOffset > 0) {
                                        this.translationX = horizontalOffset
                                    }
                                }

                            /*.graphicsLayer {
                                    val offset = pagerState.currentPageOffsetFraction + pagerState.currentPage - page
                                    this.translationX = maxOf(offset, 0.0f) * 300.dp.toPx()
                                }*/
                        )

                        Box(
                            Modifier
                                .height(150.dp)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        /**
                                         * We use a hardcoded color to avoid white theme
                                         * having a white shadow
                                         * */
                                        0.5f to Color(0xB3111111)
                                    )
                                )
                        )

                        Box(
                            contentAlignment =
                                if (isHorizontal) {
                                    Alignment.BottomStart
                                } else {
                                    Alignment.BottomCenter
                                },
                            modifier = Modifier
                                .padding(
                                    start = MaterialTheme.padding.medium,
                                    end = MaterialTheme.padding.medium,
                                    bottom = MaterialTheme.padding.large
                                )
                                .fillMaxWidth()
                        ) {
                            var imageVisible by rememberSaveable { mutableStateOf(true) }
                            val request = hero.response.logoImageRequest()
                            if (!hero.isLoading && request != null) {
                                AsyncImage(
                                    model = request,
                                    alpha = if (imageVisible) {
                                        1.0f
                                    } else {
                                        0.0f
                                    },
                                    contentDescription = null,
                                    onError = {
                                        imageVisible = false
                                    },
                                    onLoading = {
                                        imageVisible = true
                                    },
                                    onSuccess = {
                                        imageVisible = true
                                    },
                                    modifier = Modifier
                                        .height(100.dp)
                                        .widthIn(min = 100.dp, max = 200.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                            if ((!imageVisible || request == null) && !hero.isLoading) {
                                Text(
                                    text = hero.response.name,
                                    /** Hardcode the color as we always want white on black
                                     * no matter the theme */
                                    color = whiteColor,
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    textAlign =
                                        if (isHorizontal) {
                                            TextAlign.Start
                                        } else {
                                            TextAlign.Center
                                        },
                                )
                            }
                        }
                    }
                }
                DotsIndicator(pagerState.currentPage, pagerState.settledPage, pagerState.pageCount)
            }

            Spacer(Modifier.height(MaterialTheme.padding.extraSmall))

            val uuid = row.sorted[pagerState.currentPage]
            val hero = row[uuid]!!

            if (hero.isLoading) {
                Column(
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Spacer(modifier = Modifier.height(MaterialTheme.padding.extraSmall))
                    LoadingLine(0.7f)
                    LoadingLine()
                    LoadingLine()
                    LoadingLine(0.4f)
                }
            } else {
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        space = MaterialTheme.padding.small
                    ),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium)
                ) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        val tvType = hero.response.type
                        val contentRating = hero.response.contentRating
                        if (contentRating != null) {
                            Text(
                                text = contentRating,
                                modifier = Modifier
                                    .rounded()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(
                                        vertical = MaterialTheme.padding.extraSmall,
                                        horizontal = MaterialTheme.padding.small
                                    )
                            )
                        }

                        if (tvType != null) {
                            Text(text = stringResource(tvType.toStringRes()))
                        }
                        if (hero.response.year != null) {
                            Text(text = hero.response.year.toString())
                        }
                        if (tvType != null) {
                            val episodes = hero.response.episodes.maxOfOrNull { it.value }

                            when (tvType) {
                                TvType.AnimeMovie, TvType.Live, TvType.Movie, TvType.Torrent, TvType.Video -> {
                                    if (hero.response.duration != null) {
                                        Text(text = hero.response.duration.toString())
                                    }
                                }

                                TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.TvSeries -> {
                                    if (episodes != null && episodes > 0) {
                                        Text(text = "$episodes ${stringResource(R.string.episodes)}")
                                    }
                                }

                                else -> {}
                            }
                        }
                        StarText(hero.response.score)
                        hero.response.tags.take(10).forEach { tag ->
                            Text(
                                style = MaterialTheme.typography.bodyMedium,
                                text = tag,
                                modifier = Modifier
                                    .rounded()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(
                                        vertical = MaterialTheme.padding.extraSmall,
                                        horizontal = MaterialTheme.padding.small
                                    )
                            )
                        }
                    }
                }
                /*if (hero.response.tags.isNotEmpty()) {
                    FlowRow(
                        itemVerticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium)
                    ) {
                        hero.response.tags.take(10).forEach { tag ->
                            Text(
                                style = MaterialTheme.typography.bodyMedium,
                                text = tag,
                                modifier = Modifier
                                    .rounded()
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(
                                        vertical = MaterialTheme.padding.extraSmall,
                                        horizontal = MaterialTheme.padding.small
                                    )
                            )
                        }
                    }
                }*/

                val plot = hero.response.plot?.html()

                if (!plot.isNullOrBlank()) {
                    var plotShown by remember { mutableStateOf(false) }
                    if (plotShown) {
                        AlertDialog(
                            properties = DialogProperties(usePlatformDefaultWidth = false),
                            containerColor = MaterialTheme.colorScheme.background,
                            onDismissRequest = {
                                plotShown = false
                            },
                            title = {
                                Text(
                                    text = stringResource(R.string.synopsis),
                                )
                            },
                            text = {
                                Text(
                                    text = plot,
                                    modifier = Modifier.verticalScroll(rememberScrollState()),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            },
                            confirmButton = {
                            },
                            dismissButton = {
                                BlackButton(text = stringResource(R.string.dismiss)) {
                                    plotShown = false
                                }
                            }
                        )
                    }

                    Text(
                        text = plot,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = MaterialTheme.padding.small)
                            .rounded()
                            .clickable {
                                plotShown = true
                            }
                            .padding(MaterialTheme.padding.small)
                    )
                }
            }
            Spacer(Modifier.height(MaterialTheme.padding.extraSmall))
        }
    }

    @Composable
    fun TvHeroRow(row: SearchableData<Uuid, ImmutableHero>, onAction: (HomeAction) -> Unit) {
        if (row.sorted.isEmpty()) {
            return
        }

        val pagerState = rememberPagerState(initialPage = 0) { row.sorted.size }

        /** Preload prev and next */
        SideEffect(pagerState.currentPage) {
            for (index in pagerState.currentPage - 1..pagerState.currentPage + 1) {
                val uuid = row.sorted.getOrNull(index) ?: continue
                onAction(HomeAction.SelectHero(uuid))
            }
        }

        val imageVisible = rememberSaveable { mutableMapOf<Uuid, Boolean>() }
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            modifier = Modifier.padding(
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.medium,
                bottom = MaterialTheme.padding.medium
            )
        ) {
            var hasFocus by remember { mutableStateOf(false) }

            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(grayColor)
                    .rounded()
                    .onFocusChanged { newFocus ->
                        hasFocus = newFocus.hasFocus
                    }
                    .whiteOutline(
                        hasFocus = hasFocus, shape = RoundedShape()
                    )) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.semantics { role = Role.Carousel },
                    // itemSpacing = MaterialTheme.padding.medium
                ) { page ->
                    val uuid = row.sorted[page]
                    val hero = row[uuid]!!
                    val interactionSource = remember { MutableInteractionSource() }

                    Box(contentAlignment = Alignment.BottomStart) {
                        AsyncImage(
                            model = if (hero.isLoading) {
                                null
                            } else {
                                hero.response.backgroundImageRequest()
                            },
                            fallback = ColorPainter(Color.Transparent),
                            /**
                             * Error is not desirable as it acts as transparent
                             * error = painterResource(R.drawable.poster),
                             * */
                            contentDescription = hero.response.name,
                            contentScale = ContentScale.Crop,
                            clipToBounds = true,
                            alignment = BiasAlignment(0f, -0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize()
                                .height(
                                    if (hasFocus) {
                                        300.dp
                                    } else {
                                        200.dp
                                    }
                                )
                                .onFocusChanged { newFocus ->
                                    if (newFocus.isFocused) {
                                        onAction(HomeAction.SelectHero(uuid))
                                    }
                                }
                                .let { modifier ->
                                    if (hero.isLoading) {
                                        modifier.loading()
                                    } else {
                                        modifier
                                    }
                                }
                                .clickable(
                                    indication = null,
                                    enabled = true,
                                    onClickLabel = stringResource(R.string.home_more_info),
                                    role = Role.Image,
                                    interactionSource = interactionSource
                                ) {
                                    loadResult(
                                        hero.response.url, hero.response.apiName, hero.response.name
                                    )
                                })

                        Box(
                            contentAlignment = Alignment.BottomStart,
                            modifier = Modifier
                                .padding(
                                    start = MaterialTheme.padding.medium,
                                    end = MaterialTheme.padding.medium,
                                    bottom = MaterialTheme.padding.large
                                )
                                .fillMaxWidth()
                        ) {
                            // var imageVisible by rememberSaveable { mutableStateOf(true) }
                            val model = if (hero.isLoading) {
                                null
                            } else {
                                hero.response.logoImageRequest()
                            }

                            if (model == null) {
                                imageVisible[hero.response.uuid] = false
                            } else {
                                AsyncImage(
                                    model = model,
                                    alpha = if (imageVisible[hero.response.uuid] == true) {
                                        1.0f
                                    } else {
                                        0.0f
                                    },
                                    contentDescription = null,
                                    onError = {
                                        imageVisible[hero.response.uuid] = false
                                    },
                                    onLoading = {
                                        imageVisible[hero.response.uuid] = true
                                    },
                                    onSuccess = {
                                        imageVisible[hero.response.uuid] = true
                                    },
                                    modifier = Modifier
                                        .height(100.dp)
                                        .widthIn(min = 100.dp, max = 200.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
                DotsIndicator(pagerState.currentPage, pagerState.settledPage, pagerState.pageCount)
            }

            Spacer(Modifier.height(MaterialTheme.padding.extraSmall))

            val uuid = row.sorted[pagerState.currentPage]
            val hero = row[uuid]!!

            if (imageVisible[hero.response.uuid] != true && !hero.isLoading) {
                Text(text = hero.response.name, style = MaterialTheme.typography.titleLarge)
            }

            val isPreview = LocalInspectionMode.current
            if (!hasFocus && !isPreview) {
                return@Column
            }

            if (hero.isLoading) {
                Spacer(modifier = Modifier.height(MaterialTheme.padding.extraSmall))
                LoadingLine(0.4f)
                LoadingLine()
                LoadingLine()
                LoadingLine(0.7f)
            } else {
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    maxLines = 1
                ) {
                    hero.response.contentRating?.let { tag ->
                        Tag(tag)
                    }
                    val tvType = hero.response.type
                    if (tvType != null) {
                        Text(text = stringResource(tvType.toStringRes()))
                    }
                    if (hero.response.year != null) {
                        Text(text = hero.response.year.toString())
                    }
                    if (tvType != null) {
                        val episodes = hero.response.episodes.maxOfOrNull { it.value }

                        when (tvType) {
                            TvType.AnimeMovie, TvType.Live, TvType.Movie, TvType.Torrent, TvType.Video -> {
                                if (hero.response.duration != null) {
                                    Text(text = hero.response.duration.toString())
                                }
                            }

                            TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.TvSeries -> {
                                if (episodes != null && episodes > 0) {
                                    Text(text = "$episodes ${stringResource(R.string.episodes)}")
                                }
                            }

                            else -> {}
                        }
                    }
                    StarText(hero.response.score)

                    hero.response.tags.take(10).forEach { tag ->
                        Tag(tag)
                    }
                }

                val plot = hero.response.plot
                if (!plot.isNullOrBlank()) {
                    Text(
                        text = plot.html(),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }

    @Composable
    fun StarText(score: Score?) {
        score?.toStringNull(minScore = 0.1, maxScore = 10)?.let { score ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = score)
                Spacer(Modifier.width(MaterialTheme.padding.extraSmall * 0.5f))
                val bitmap = LocalItemConfiguration.current.star

                Icon(
                    painter = BitmapPainter(bitmap),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.height(TINY_SIZE)
                )
            }
        }
    }

    @Composable
    fun Tag(tag: String) {
        Text(
            text = tag, modifier = Modifier
                .rounded()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(
                    vertical = MaterialTheme.padding.extraSmall,
                    horizontal = MaterialTheme.padding.small
                )
        )
    }

    @Composable
    fun TvLoadingRow() {
        Column {
            LoadingLine(0.4f, modifier = Modifier.padding(MaterialTheme.padding.medium))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
            ) {
                items(30) {
                    LoadingPoster(isHorizontal = false)
                }
            }
        }
    }

    @Composable
    fun LoadingPoster(isHorizontal: Boolean) {
        val settings = LocalItemConfiguration.current
        Column {
            Box(
                modifier = Modifier
                    .width(posterWidth(isHorizontal))
                    .aspectRatio(posterAspectRatio(isHorizontal))
                    .loading()
                    .fadedOutline()
            )
            if (settings.title && settings.bottomTitle) {
                Spacer(modifier = Modifier.height(50.dp))
            }
        }
    }

    fun bookmarkString(index: Int) =
        when (index) {
            0 -> R.string.type_watching
            1 -> R.string.type_completed
            2 -> R.string.type_on_hold
            3 -> R.string.type_dropped
            4 -> R.string.type_plan_to_watch
            else -> R.string.type_none
        }


    @Composable
    fun PhoneBookmarkRow(
        activeInternalId: Int,
        data: SearchableDataState<Int, ImmutableSearchResponse, ImmutableBookmarkSet>,
        onAction: (HomeAction) -> Unit
    ) {
        val filteredItems = data.state.visibleOrder
        require(filteredItems.isNotEmpty())

        val pagerState = rememberPagerState(
            initialPage = filteredItems.indexOf(activeInternalId).coerceAtLeast(0)
        ) { filteredItems.size }

        /**
         * In the case of moving the last item from a selected row,
         * it refocused on the last instead of crashing
         * */
        LaunchedEffect(filteredItems.size) {
            if (pagerState.currentPage >= filteredItems.size) {
                pagerState.scrollToPage(filteredItems.size - 1)
            }
        }

        val rowExpanded = rememberSaveable { mutableStateOf(false) }

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .focusOutline()
                .clickable {
                    rowExpanded.value = true
                }
                .padding(
                    top = MaterialTheme.padding.extraSmall,
                    bottom = MaterialTheme.padding.extraSmall,
                    end = MaterialTheme.padding.medium
                )) {
            HorizontalTab(
                modifier = Modifier.weight(1.0f),
                pagerState = pagerState,
                size = filteredItems.size,
                name = {
                    stringResource(bookmarkString(filteredItems[it]))
                },
                containerColor = Color.Transparent,
                edgePadding = MaterialTheme.padding.medium,
                fillWidth = false,
            )
            Spacer(Modifier.width(MaterialTheme.padding.small))
            Icon(
                painter = painterResource(R.drawable.chevron_right),
                contentDescription = stringResource(R.string.home_more_info)
            )
        }

        val focusedInternalId =
            filteredItems.getOrNull(pagerState.currentPage) ?: filteredItems.last()

        LaunchedEffect(focusedInternalId) {
            onAction(HomeAction.SetBookmarkSet(persistentSetOf(focusedInternalId)))
        }

        /*LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup()
                .focusRestorer(defaultFocusRequester),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            contentPadding = PaddingValues(horizontal = MaterialTheme.padding.small)
        ) {
            itemsIndexed(data.sorted, key = {index,internalId -> internalId}) { index, internalId ->
                WhiteFilterChip(
                    modifier = Modifier,
                    selected = focusedInternalId == internalId,
                    label = stringResource(bookmarkString(index = internalId)),
                ) {
                    focusedIndex = index
                }
            }
        }*/
        Spacer(Modifier.height(MaterialTheme.padding.small))

        val rows = arrayOf(
            rememberLazyListState(),
            rememberLazyListState(),
            rememberLazyListState(),
            rememberLazyListState(),
            rememberLazyListState(),
            rememberLazyListState()
        )

        key("bookmark id" to activeInternalId) {
            val alpha = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                alpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween()
                )
            }
            Box(modifier = Modifier.graphicsLayer { this.alpha = alpha.value }) {
                PhoneResumeRow(
                    showTitle = false,
                    listState = rows[activeInternalId],
                    title =
                        stringResource(bookmarkString(activeInternalId)),
                    row = data.internalData,
                    onAction = onAction,
                    rowExpanded = rowExpanded,
                )
            }
        }
    }

    //@OptIn(ExperimentalFoundationApi::class)
    @Composable
    fun TvBookmarkRow(
        data: SearchableDataState<Int, ImmutableSearchResponse, ImmutableBookmarkSet>,
        activeInternalId: Int,
        onAction: (HomeAction) -> Unit
    ) {
        Column(
            modifier = Modifier.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium)
        ) {
            //al pxValue = with(LocalDensity.current) { MaterialTheme.padding.medium.toPx() }
            //val newBringIntoViewSpec = remember(pxValue) { LeftAlignedFocusFollower(pxValue) }

            var focusedIndex by rememberSaveable {
                mutableIntStateOf(
                    data.state.visibleOrder.indexOf(
                        activeInternalId
                    ).coerceAtLeast(0)
                )
            }

            val listState = rememberLazyListState(focusedIndex)
            val scope = rememberCoroutineScope()
            val filteredItems = data.state.visibleOrder

            val focusedInternalId = filteredItems.getOrNull(focusedIndex) ?: filteredItems.last()
            SideEffect(focusedInternalId) {
                onAction(HomeAction.SetBookmarkSet(persistentSetOf(focusedInternalId)))
            }

            //CompositionLocalProvider(LocalBringIntoViewSpec provides newBringIntoViewSpec) {
            val defaultFocusRequester = remember { FocusRequester() }
            // Box {
            val hasFocus = remember { mutableStateOf(false) }
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                modifier = Modifier
                    .focusRestorer(defaultFocusRequester)
                    .onFocusChanged { newFocus ->
                        hasFocus.value = newFocus.hasFocus
                    }
            ) {
                itemsIndexed(filteredItems, key = { _, i -> i }) { index, internalId ->
                    Button(
                        onClick = {
                            scope.launch {
                                focusedIndex = index
                                listState.scrollToItem(index = index)
                            }
                        },
                        colors =
                            if (focusedIndex == index) {
                                if (hasFocus.value) {
                                    Colors.whiteButton
                                } else {
                                    Colors.blackButton
                                }
                            } else {
                                Colors.blackTransparentButton
                            },
                        modifier = Modifier
                            .let { modifier ->
                                if (focusedIndex == index) {
                                    modifier.focusRequester(defaultFocusRequester)
                                } else {
                                    modifier
                                }
                            }
                            .onFocusChanged { newFocus ->
                                if (newFocus.hasFocus) {
                                    focusedIndex = index
                                }
                            },
                    ) {
                        Text(text = stringResource(bookmarkString(index = internalId)))
                    }
                }
                /*item("tail") {
                    Spacer(modifier = Modifier.width(LocalWindowInfo.current.containerSize.width.dp))
                }*/
            }

            /*Row {
                Spacer(modifier = Modifier.width(MaterialTheme.padding.medium))
                Button(
                    onClick = {},
                    enabled = false,
                    colors =
                        if (hasFocus.value) {
                            ButtonColors(
                                containerColor = MaterialTheme.colorScheme.onBackground,
                                contentColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContainerColor = MaterialTheme.colorScheme.onBackground,
                                disabledContentColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        } else {
                            ButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onBackground
                            )
                        },
                ) {
                    Text(text = stringResource(bookmarkString(index = focusedInternalId)))
                }
            }*/
            //}
            //}

            val rowListState =
                rememberSaveable(activeInternalId, saver = LazyListState.Saver) { LazyListState() }

            /*val rows = arrayOf(
                rememberLazyListState(),
                rememberLazyListState(),
                rememberLazyListState(),
                rememberLazyListState(),
                rememberLazyListState(),
                rememberLazyListState()
            )*/


            /**
             * Key is needed to reset to focus
             * between two different compositions of different rows.
             * */
            key("bookmark id" to activeInternalId) {
                val alpha = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    alpha.animateTo(
                        targetValue = 1f,
                        animationSpec = tween()
                    )
                }
                Box(modifier = Modifier.graphicsLayer { this.alpha = alpha.value }) {
                    TvResumeRow(
                        showTitle = false,
                        listState = rowListState,
                        title = stringResource(bookmarkString(activeInternalId)),
                        row = data.internalData,
                        onAction = onAction,
                    )
                }
            }
        }
    }

    @Composable
    fun TvResumeRow(
        title: String,
        showTitle: Boolean,
        row: SearchableData<Int, ImmutableSearchResponse>,
        listState: LazyListState = rememberLazyListState(),
        onAction: (HomeAction) -> Unit
    ) {
        TvRow(
            rowName = title,
            isExpandable = true,
            isHorizontal = false,
            isLoading = false,
            showTitle = showTitle,
            listState = listState,
            items = row.sorted,
            key = { _, id -> id },
            transform = { id -> row[id]!! },
            onAction = onAction
        )
    }

    /** Redirect the standard Open -> Play for pressing a continue watching item */
    fun redirectToPlay(onAction: (HomeAction) -> Unit): (HomeAction) -> Unit = { action ->
        if (action !is HomeAction.ResultAction || action.data.operation != SearchResponseOperation.Open) {
            onAction(action)
        } else {
            onAction(
                HomeAction.ResultAction(
                    SearchResponseAction(
                        response = action.data.response,
                        operation = SearchResponseOperation.Play
                    )
                )
            )
        }
    }

    @Composable
    fun PhoneResumeRow(
        title: String,
        showTitle: Boolean,
        row: SearchableData<Int, ImmutableSearchResponse>,
        listState: LazyListState = rememberLazyListState(),
        onAction: (HomeAction) -> Unit,
        rowExpanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    ) {
        PhoneRow(
            rowExpanded = rowExpanded,
            rowName = title,
            isExpandable = true,
            isHorizontal = false,
            isLoading = false,
            showTitle = showTitle,
            listState = listState,
            items = row.sorted,
            key = { _, id -> id },
            transform = { id -> row[id]!! },
            onAction = onAction
        )
    }

    @Composable
    fun TvSearchRow(
        row: ImmutableHomePageList,
        onAction: (HomeAction) -> Unit,
    ) {
        TvRow(
            rowName = row.name,
            isExpandable = true,
            isHorizontal = row.isHorizontalImages,
            isLoading = row.isLoading,
            showTitle = true,
            items = row.items,
            key = { _, item -> item.uuid },
            transform = { response -> response },
            onAction = onAction
        )
    }

    @Composable
    fun PhoneSearchRow(
        row: ImmutableHomePageList,
        rowExpanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
        onAction: (HomeAction) -> Unit,
    ) {
        PhoneRow(
            rowExpanded = rowExpanded,
            rowName = row.name,
            isExpandable = true,
            isHorizontal = row.isHorizontalImages,
            isLoading = row.isLoading,
            showTitle = true,
            items = row.items,
            key = { _, item -> item.uuid },
            transform = { response -> response },
            onAction = onAction,
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun <T, V : Any> PhoneRow(
        rowName: String,
        isExpandable: Boolean,
        rowExpanded: MutableState<Boolean>,
        isHorizontal: Boolean,
        isLoading: Boolean,
        showTitle: Boolean,
        listState: LazyListState = rememberLazyListState(),
        items: PersistentList<T>,
        key: (Int, T) -> V,
        transform: (T) -> ImmutableSearchResponse,
        onAction: (HomeAction) -> Unit
    ) {
        val searchAction = remember<(SearchResponseAction) -> Unit>(onAction) {
            { item ->
                onAction(HomeAction.ResultAction(item))
            }
        }

        var rowExpanded by rowExpanded
        val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

        if (rowExpanded) {
            val rowListState = rememberLazyGridState()
            val shouldLoadMore = remember {
                derivedStateOf {
                    val lastVisibleIndex =
                        rowListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    val totalItems = rowListState.layoutInfo.totalItemsCount
                    totalItems > 0 && lastVisibleIndex >= totalItems - 5
                }
            }
            SideEffect(shouldLoadMore.value) {
                if (shouldLoadMore.value && !isLoading && isExpandable) {
                    onAction(HomeAction.Expand(rowName))
                }
            }

            val scope = rememberCoroutineScope()
            ModalBottomSheet(
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                scrimColor = MaterialTheme.colorScheme.background.copy(0.5f),
                onDismissRequest = {
                    rowExpanded = false
                },
                modifier = Modifier.fillMaxSize(),
                dragHandle = { },
                shape = RectangleShape
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clickable(
                            onClick = {
                                scope.launch {
                                    sheetState.hide()
                                }.invokeOnCompletion {
                                    rowExpanded = false
                                }
                            }
                        )
                        .padding(horizontal = MaterialTheme.padding.medium)
                ) {
                    Text(
                        text = rowName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        painter = painterResource(R.drawable.keyboard_arrow_down),
                        contentDescription = null,
                    )
                }

                val posterWidth = posterWidth(isHorizontal)
                val imageSize = calculateImageSize(isHorizontal)

                if (items.isEmpty()) {
                    Text(
                        style = MaterialTheme.typography.bodyLarge,
                        text = org.jetbrains.compose.resources.stringResource(Res.string.no_results_found),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    val isLandscape =
                        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (isLandscape) 6 else 3),
                        state = rowListState,
                        modifier = Modifier,
                        contentPadding = PaddingValues(
                            horizontal = MaterialTheme.padding.medium,
                            vertical = MaterialTheme.padding.extraSmall
                        ),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                    ) {
                        itemsIndexed(items, key = key) { _, t ->
                            val response = transform(t)
                            SearchResponseItem(
                                imageSize = imageSize,
                                translation = ::translation,
                                response = response,
                                onAction = searchAction,
                                showText = true,
                                isHorizontal = isHorizontal,
                                modifier = Modifier
                                    .width(posterWidth)
                                    .focusOutline(),
                                bottomContent = response.watchEpisode?.let { watchEpisode ->
                                    {
                                        CustomText(
                                            response = response,
                                            watchEpisode = watchEpisode
                                        )
                                    }
                                })
                        }
                        if (isLoading) {
                            items(10) {
                                Column {
                                    val settings = LocalItemConfiguration.current
                                    Box(
                                        modifier = Modifier
                                            .aspectRatio(
                                                if (isHorizontal) {
                                                    HORIZONTAL_ASPECT_RATIO
                                                } else {
                                                    VERTICAL_ASPECT_RATIO
                                                }
                                            )
                                            .loading()
                                            .fadedOutline()
                                    )
                                    if (settings.title && settings.bottomTitle) {
                                        Spacer(modifier = Modifier.height(50.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.animateContentSize()) {
            if (showTitle) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusOutline()
                        .clickable {
                            rowExpanded = true
                        }
                        .padding(MaterialTheme.padding.medium)
                ) {
                    Text(
                        text = rowName,
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        painter = painterResource(R.drawable.chevron_right),
                        contentDescription = stringResource(R.string.home_more_info)
                    )
                }
            }

            var hasFocus by remember { mutableStateOf(false) }
            val shouldLoadMore = remember {
                derivedStateOf {
                    val lastVisibleIndex =
                        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    val totalItems = listState.layoutInfo.totalItemsCount
                    // Do not expand if zero, as it is probably loading
                    totalItems > 0 && lastVisibleIndex >= totalItems - 5
                }
            }
            SideEffect(shouldLoadMore.value) {
                if (shouldLoadMore.value && !isLoading && isExpandable) {
                    onAction(HomeAction.Expand(rowName))
                }
            }
            val posterWidth = posterWidth(isHorizontal)
            val imageSize = calculateImageSize(isHorizontal)
            val focusRequester = remember { FocusRequester() }
            val touchSlop = LocalViewConfiguration.current.touchSlop
            CompositionLocalProvider(LocalViewConfiguration provides (object :
                ViewConfiguration by LocalViewConfiguration.current {
                override val touchSlop: Float = touchSlop * 2.0f
            })) {
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                    contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                    modifier = Modifier
                        .onFocusChanged { newFocus ->
                            hasFocus = newFocus.hasFocus
                        }
                        .focusGroup()
                        .focusRestorer(fallback = focusRequester),
                    verticalAlignment = Alignment.CenterVertically) {
                    itemsIndexed(items, key = key) { index, t ->
                        val response = transform(t)
                        val isFirstItem = index == 0
                        SearchResponseItem(
                            imageSize = imageSize,
                            translation = ::translation,
                            response = response,
                            onAction = searchAction,
                            showText = true,
                            isHorizontal = isHorizontal,
                            modifier = Modifier
                                .width(posterWidth)
                                .focusOutline()
                                .let { modifier ->
                                    if (isFirstItem) {
                                        modifier.focusRequester(focusRequester)
                                    } else {
                                        modifier
                                    }
                                }
                                .animateItem(),
                            bottomContent = response.watchEpisode?.let { watchEpisode ->
                                {
                                    CustomText(
                                        response = response,
                                        watchEpisode = watchEpisode
                                    )
                                }
                            })
                    }
                    if (isLoading) {
                        items(10) {
                            LoadingPoster(isHorizontal)
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    fun <T, V : Any> TvRow(
        rowName: String,
        isExpandable: Boolean,
        isHorizontal: Boolean,
        isLoading: Boolean,
        showTitle: Boolean,
        listState: LazyListState = rememberLazyListState(),
        items: PersistentList<T>,
        key: (Int, T) -> V,
        transform: (T) -> ImmutableSearchResponse,
        onAction: (HomeAction) -> Unit
    ) {
        val searchAction = remember<(SearchResponseAction) -> Unit>(onAction) {
            { item ->
                onAction(HomeAction.ResultAction(item))
            }
        }

        val posterWidth = posterWidth(isHorizontal)
        val imageSize = calculateImageSize(isHorizontal)
        val pxValue = with(LocalDensity.current) { MaterialTheme.padding.medium.toPx() }
        val newBringIntoViewSpec = remember(pxValue) { LeftAlignedFocusFollower(pxValue) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides newBringIntoViewSpec) {
            Column {
                if (showTitle) {
                    Text(
                        text = rowName,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Box(
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val isPreview = LocalInspectionMode.current
                    val lastFocusIndex = rememberSaveable {
                        mutableIntStateOf(0)
                    }
                    var hasFocus by remember { mutableStateOf(false) }
                    val shouldLoadMore = remember {
                        derivedStateOf {
                            val lastVisibleIndex =
                                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            val totalItems = listState.layoutInfo.totalItemsCount
                            // Do not expand if zero, as it is probably loading
                            totalItems > 0 && lastVisibleIndex >= totalItems - 5
                        }
                    }

                    SideEffect(shouldLoadMore.value) {
                        if (shouldLoadMore.value && !isLoading && isExpandable) {
                            onAction(HomeAction.Expand(rowName))
                        }
                    }
                    val focusRequester = remember { FocusRequester() }

                    LazyRow(
                        state = listState,
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                        contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                        modifier =
                            Modifier
                                .onFocusChanged { newFocus ->
                                    hasFocus = newFocus.hasFocus
                                }
                                .focusGroup()
                                .focusRestorer(focusRequester),
                        verticalAlignment = Alignment.CenterVertically) {
                        itemsIndexed(items, key = key) { index, t ->
                            val response = transform(t)
                            val isFirstItem = 0 == index
                            var isFocused by remember { mutableStateOf(false) }
                            SearchResponseItem(
                                imageSize = imageSize,
                                translation = ::translation,
                                response = response,
                                onAction = searchAction,
                                showText = false,
                                onRelease = true,
                                isHorizontal = isHorizontal,
                                modifier = Modifier
                                    .width(
                                        posterWidth + if (isFocused) {
                                            FOCUS_EXTRA_WIDTH
                                        } else {
                                            0.dp
                                        }
                                    )
                                    .alpha(
                                        if (isFocused) {
                                            0.0f
                                        } else {
                                            1.0f
                                        }
                                    )
                                    .onFocusChanged { newFocus ->
                                        isFocused = newFocus.hasFocus
                                        if (newFocus.isFocused) {
                                            lastFocusIndex.intValue = index
                                        }
                                    }
                                    .let { modifier ->
                                        if (isFirstItem) {
                                            modifier.focusRequester(focusRequester)
                                        } else {
                                            modifier
                                        }
                                    }
                            )
                        }
                        if (isLoading) {
                            items(10) {
                                LoadingPoster(isHorizontal)
                            }
                        }
                        item("tail") {
                            Spacer(modifier = Modifier.width(LocalWindowInfo.current.containerSize.width.dp))
                        }
                    }

                    val overlayResponse: ImmutableSearchResponse? =
                        lastFocusIndex.intValue.let(items::getOrNull)?.let(transform)
                    if ((hasFocus || isPreview) && overlayResponse != null) {
                        //val settings = LocalItemConfiguration.current
                        Row {
                            Spacer(modifier = Modifier.width(MaterialTheme.padding.medium))
                            Column {
                                SearchResponseItem(
                                    translation = ::translation,
                                    imageSize = imageSize,
                                    /*customImage = {
                                        val errorPainter = BitmapPainter(
                                            if (isHorizontal) {
                                                settings.horizontalFallbackPoster
                                            } else {
                                                settings.verticalFallbackPoster
                                            }
                                        )
                                        Crossfade(targetState = overlayResponse) { target ->
                                            AsyncImage(
                                                contentScale = ContentScale.Crop,
                                                model = target.imageRequest(imageSize),
                                                contentDescription = target.name,
                                                error = errorPainter,
                                                fallback = errorPainter,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    },*/
                                    response = overlayResponse,
                                    onAction = searchAction,
                                    innerModifier = Modifier.whiteOutline(hasFocus = true),
                                    showText = true,
                                    isClickable = false,
                                    isHorizontal = isHorizontal,
                                    modifier = Modifier
                                        .width(posterWidth + FOCUS_EXTRA_WIDTH)
                                        .background(MaterialTheme.colorScheme.background),
                                    bottomContent = overlayResponse.watchEpisode?.let { watchEpisode ->
                                        {
                                            CustomText(
                                                response = overlayResponse,
                                                watchEpisode = watchEpisode
                                            )
                                        }
                                    })
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    @ReadOnlyComposable
    fun seasonName(episode: Int?, season: Int?): String? {
        val rEpisode = if (episode == null || episode <= 0) null else episode
        val rSeason = if (season == null || season <= 0) null else season
        return if (rEpisode != null && rSeason != null) {
            val seasonNameShort = stringResource(R.string.season_short)
            val episodeNameShort = stringResource(R.string.episode_short)
            "$seasonNameShort${rSeason} · $episodeNameShort${rEpisode}"
        } else if (rEpisode != null) {
            val episodeName = stringResource(R.string.episode)
            "$episodeName $rEpisode"
        } else null
    }

    @Composable
    fun CustomText(response: ImmutableSearchResponse, watchEpisode: ImmutableWatchEpisode) {
        val text = seasonName(
            episode = watchEpisode.episode,
            season = watchEpisode.season
        )
            ?: response.watchPosition?.let { watchPosition ->
                (watchPosition.duration - watchPosition.position).toComponents { hours, minutes, _, _ ->
                    if (hours > 0) {
                        stringResource(
                            R.string.next_episode_time_hour_format,
                            hours,
                            minutes
                        )
                    } else if (minutes > 0) {
                        stringResource(
                            R.string.next_episode_time_min_format,
                            hours,
                            minutes
                        )
                    } else {
                        null
                    }
                }
            }
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (text != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Spacer(modifier = Modifier.width(MaterialTheme.padding.small))
                    Icon(
                        painter = painterResource(R.drawable.netflix_play),
                        tint = whiteColor,
                        contentDescription = null,
                        modifier = Modifier.size(TINY_SIZE)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = whiteColor,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val progress = response.watchPosition?.let { watchPosition ->
                if (watchPosition.duration.isPositive()) {
                    watchPosition.position / watchPosition.duration
                } else {
                    null
                }
            }?.toFloat() ?: 0.0f

            LinearProgressIndicator(
                progress = {
                    progress
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MaterialTheme.padding.small),
                color = whiteColor,
                trackColor = whiteColor.copy(alpha = 0.2f),
                gapSize = 0.dp,
                drawStopIndicator = {}
            )

            /*Text(
                text = response.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = if (text != null) {
                    1
                } else {
                    2
                },
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )*/
        }
    }

    @Composable
    fun EditMenu(onDismissRequest: () -> Unit, onAction: (HomeAction) -> Unit, state: HomeState) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            textContentColor = MaterialTheme.colorScheme.onBackground,
            onDismissRequest = onDismissRequest,
            confirmButton = {
            },
            dismissButton = {},
            text = {
                val settings = rememberAccountData()
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SwitchPreferenceWidget(
                        preference = settings.home.heroEnabled,
                        title = stringResource(R.string.hero),
                        modifier = Modifier.rounded()
                    )
                    SwitchPreferenceWidget(
                        preference = settings.home.continueWatchingEnabled,
                        title = stringResource(R.string.continue_watching),
                        modifier = Modifier.rounded()
                    )
                    SwitchPreferenceWidget(
                        preference = settings.home.bookmarksEnabled,
                        title = stringResource(R.string.error_bookmarks_text),
                        modifier = Modifier.rounded()
                    )

                    val removedRows by settings.home.removedRows.collectAsState()
                    for ((apiName, name) in state.rowsOrdered) {
                        val id = "$apiName/$name"
                        SwitchPreferenceWidget(
                            title = name,
                            checked = !removedRows.contains(id),
                            onCheckedChanged = { isChecked ->
                                settings.home.removedRows.set(
                                    if (isChecked) {
                                        removedRows - id
                                    } else {
                                        removedRows + id
                                    }
                                )
                            },
                            modifier = Modifier.rounded()
                        )
                    }
                }
            },
            title = {
                Text(text = stringResource(R.string.title_home))
            })
    }

    @Composable
    fun PhoneHeader(
        state: HomeState, onAction: (HomeAction) -> Unit
    ) {
        val activity = LocalActivity.current
        val api = state.activeApi

        var editMenu by remember { mutableStateOf(false) }
        if (editMenu) {
            EditMenu(
                state = state,
                onAction = onAction, onDismissRequest = {
                    editMenu = false
                })
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                MaterialTheme.padding.small,
                Alignment.Start
            ),
            modifier = Modifier.padding(
                top = MaterialTheme.padding.medium,
                start = MaterialTheme.padding.extraSmall,
                end = MaterialTheme.padding.extraSmall
            )
        ) {
            val textFieldState = rememberTextFieldState()

            SettingsFragmentScreen.SettingsSearch(
                placeHolder = if (api != null) {
                    stringResource(R.string.search_hint_site, api)
                } else {
                    stringResource(R.string.search_hint)
                }, textFieldState = textFieldState, onKeyboardAction = { default ->
                    if (api != null) {
                        QuickSearchFragment.pushSearch(
                            activity = activity,
                            autoSearch = textFieldState.text.toString(),
                            providers = arrayOf(api)
                        )
                    } else {
                        QuickSearchFragment.pushSearch(
                            activity = activity, autoSearch = textFieldState.text.toString()
                        )
                    }
                    default()
                },
                trailingIcon = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        /**
                         * We show the reload button
                         * only if the provider gave an error
                         * as then the user has the option to reload
                         * if they dismissed the reload dialog.
                         *
                         * The reason why we keep this hidden otherwise is because
                         * of UI Bloat, where we have too many icons.
                         * */
                        if (state.error != null) {
                            FocusIconButton(onClick = {
                                onAction(HomeAction.Reload)
                            }, transparent = false) {
                                Icon(
                                    painter = painterResource(R.drawable.refresh),
                                    contentDescription = stringResource(R.string.reload_provider),
                                )
                            }
                        }
                        FocusIconButton(onClick = {
                            editMenu = true
                        }, transparent = false) {
                            Icon(
                                painter = painterResource(R.drawable.page_info),
                                contentDescription = stringResource(R.string.edit),
                            )
                        }
                        Spacer(Modifier.width(MaterialTheme.padding.small))
                        AccountPin(35.dp)
                        Spacer(Modifier.width(MaterialTheme.padding.extraSmall + MaterialTheme.padding.small))
                    }
                })
            /*
            FocusIconButton(onClick = {
                if (api != null) {
                    QuickSearchFragment.pushSearch(
                        activity = activity, autoSearch = null, providers = arrayOf(api)
                    )
                }
            }, transparent = false) {
                Icon(
                    painter = painterResource(R.drawable.search_icon),
                    contentDescription = stringResource(R.string.search),
                )
            }

            Spacer(Modifier.weight(1.0f))

            FocusIconButton(onClick = {
                editMenu = true
            }, transparent = false) {
                Icon(
                    painter = painterResource(R.drawable.edit_24px),
                    contentDescription = stringResource(R.string.edit),
                )
            }

            /*Button(
                onClick = {
                    if (api != null) {
                        QuickSearchFragment.pushSearch(
                            activity = activity, autoSearch = null, providers = arrayOf(api)
                        )
                    }
                },
                colors = Colors.blackTransparentButton,
                modifier = Modifier.weight(1.0f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(
                        MaterialTheme.padding.small,
                        Alignment.Start
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val title = if (api != null) {
                        stringResource(R.string.search_hint_site, api)
                    } else {
                        stringResource(R.string.search_hint)
                    }
                    Icon(
                        painter = painterResource(R.drawable.search_icon),
                        contentDescription = null,
                    )
                    Text(text = title)
                }
            }*/
            AccountPin(35.dp)*/
        }
    }

    @Composable
    fun TvHeader(state: HomeState, onAction: (HomeAction) -> Unit) {
        val defaultFocusRequester = remember { FocusRequester() }
        var editMenu by remember { mutableStateOf(false) }
        if (editMenu) {
            EditMenu(state = state, onAction = onAction, onDismissRequest = {
                editMenu = false
            })
        }
        val api = state.activeApi
        Row(
            horizontalArrangement = Arrangement.spacedBy(
                space = MaterialTheme.padding.small, alignment = Alignment.CenterHorizontally
            ),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer(fallback = defaultFocusRequester)
                .focusGroup()
                .horizontalScroll(state = rememberScrollState())
        ) {
            Spacer(Modifier.width(MaterialTheme.padding.medium))
            val activity = LocalActivity.current
            if (api != null) {
                FocusIconButton(onClick = {
                    QuickSearchFragment.pushSearch(
                        activity = activity, autoSearch = null, providers = arrayOf(api)
                    )
                }, transparent = true) {
                    Icon(
                        painter = painterResource(R.drawable.search_icon),
                        contentDescription = stringResource(R.string.search),
                    )
                }
            }

            FocusIconButton(onClick = {
                editMenu = true
            }, transparent = true) {
                Icon(
                    painter = painterResource(R.drawable.page_info),
                    contentDescription = stringResource(R.string.edit),
                )
            }

            /**
             * We show the reload button
             * only if the provider gave an error
             * as then the user has the option to reload
             * if they dismissed the reload dialog.
             *
             * The reason why we keep this hidden otherwise is because
             * of UI Bloat, where we have too many icons.
             * */
            if (state.error != null) {
                FocusIconButton(onClick = {
                    onAction(HomeAction.Reload)
                }, transparent = true) {
                    Icon(
                        painter = painterResource(R.drawable.refresh),
                        contentDescription = stringResource(R.string.reload_provider),
                    )
                }
            }

            FocusButton(
                text = if (api.isNullOrBlank()) {
                    stringResource(R.string.title_home)
                } else {
                    api
                }, onClick = {
                    onAction(HomeAction.OpenApiDialog)
                }, transparent = false, modifier = Modifier.focusRequester(defaultFocusRequester)
            )
            FocusButton(
                text = stringResource(R.string.title_search), onClick = {
                    activity?.navigate(
                        R.id.navigation_search,
                    )
                }, transparent = true
            )
            FocusButton(
                text = stringResource(R.string.library), onClick = {
                    activity?.navigate(
                        R.id.navigation_library,
                    )
                }, transparent = true
            )
            FocusButton(
                text = stringResource(R.string.title_downloads), onClick = {
                    activity?.navigate(
                        R.id.navigation_downloads,
                    )
                }, transparent = true
            )
            FocusButton(
                text = stringResource(R.string.title_settings), onClick = {
                    activity?.navigate(
                        R.id.navigation_settings,
                    )
                }, transparent = true
            )/*FocusIconButton(onClick = {
                // Navigate
            }, transparent = true) {
                Icon(
                    painter = painterResource(R.drawable.settings),
                    contentDescription = stringResource(R.string.title_settings),
                )
            }*/
            AccountPin(35.dp)
            Spacer(Modifier.width(MaterialTheme.padding.medium))
        }
    }

    @Composable
    fun SelectAPIDialog(
        dialog: SelectAPIDialog,
        selectedAPIName: String?,
        onAction: (HomeAction) -> Unit,
    ) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = {
                onAction(HomeAction.DismissDialog)
            },
            confirmButton = {

            },
            dismissButton = {},
            text = {
                val firstIndex =
                    dialog.data.sorted.indexOfFirst { dialog.data[it]?.name == selectedAPIName }
                val listState: LazyListState = rememberLazyListState(
                    if (firstIndex != -1) {
                        firstIndex + 2
                    } else {
                        0
                    }
                )
                val defaultFocusRequester = remember { FocusRequester() }

                LazyColumn(state = listState, modifier = Modifier.focusRestorer(defaultFocusRequester)) {
                    item {
                        val textState = rememberTextFieldState()
                        SideEffect(textState.text) {
                            onAction(HomeAction.SearchApi(textState.text.toString()))
                        }
                        SettingsFragmentScreen.SettingsSearch(textState)
                        Spacer(Modifier.height(MaterialTheme.padding.small))
                    }

                    item {
                        val defaultHorizontalFocusRequester = remember { FocusRequester() }
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusGroup()
                                .focusRestorer(defaultHorizontalFocusRequester),
                            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            contentPadding = PaddingValues(horizontal = MaterialTheme.padding.small)
                        ) {
                            var first = true
                            for ((text, types) in contentTypes) {
                                if (types.none(dialog.data.state::containsType)) {
                                    continue
                                }
                                val modifier = if (first) {
                                    first = false
                                    Modifier.focusRequester(defaultHorizontalFocusRequester)
                                } else {
                                    Modifier
                                }
                                item(key = text) {
                                    FilterSelection(
                                        modifier = modifier,
                                        filter = dialog.filter.tvTypes,
                                        text = text,
                                        types = types,
                                        onAction = onAction
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(MaterialTheme.padding.small))
                    }

                    if (dialog.data.sorted.isEmpty()) {
                        item("no results found") {
                            Text(
                                text = org.jetbrains.compose.resources.stringResource(Res.string.no_results_found),
                                modifier = Modifier
                                    .secondaryItemAlpha()
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    items(dialog.data.sorted, key = { uuid -> uuid }) { uuid ->
                        val api = dialog.data[uuid]!!
                        val isSelected = selectedAPIName == api.name
                        val (defaultBackgroundFocusRequester, button1FocusRequester, button2FocusRequester) = remember { FocusRequester.createRefs() }

                        val backgroundFocusRequester = if(isSelected) {
                            defaultFocusRequester
                        } else {
                            defaultBackgroundFocusRequester
                        }

                        val interactionSource = remember { MutableInteractionSource() }

                        Row(
                            verticalAlignment = Alignment.CenterVertically, modifier = Modifier
                                .fillMaxWidth()
                                .rounded()
                                .indication(
                                    interactionSource = interactionSource,
                                    indication = ripple()
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically, modifier = Modifier
                                    .weight(1.0f)
                                    .focusRequester(backgroundFocusRequester)
                                    .focusProperties {
                                        end = button1FocusRequester
                                    }
                                    .combinedClickable(
                                        indication = null,
                                        interactionSource = interactionSource,
                                        onClick = {
                                            if (isSelected) {
                                                onAction(HomeAction.SelectApi("None"))
                                            } else {
                                                onAction(HomeAction.SelectApi(api.name))
                                            }
                                            onAction(HomeAction.DismissDialog)
                                        },
                                        onLongClick = {
                                            if (api.isPinned) {
                                                onAction(HomeAction.RemovePin(api.name))
                                            } else {
                                                onAction(HomeAction.AddPin(api.name))
                                            }
                                        })
                                    .rounded()
                            ) {
                                if (isSelected) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_baseline_check_24),
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                } else {
                                    Spacer(modifier = Modifier.size(24.dp))
                                }
                                Text(
                                    text = api.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onBackground
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(MaterialTheme.padding.medium)
                                )
                            }

                            val settings =
                                (api.sourcePlugin?.let { PluginManager.plugins[it] } as? Plugin)?.openSettings
                            if (settings != null) {
                                val context = LocalContext.current
                                FocusIconButton(
                                    transparent = true,
                                    onClick = {
                                        settings(context)
                                    },
                                    modifier = Modifier
                                        .focusRequester(button1FocusRequester)
                                        .focusProperties {
                                            start = backgroundFocusRequester
                                            end = button2FocusRequester
                                        }) {
                                    Icon(
                                        painter = painterResource(R.drawable.tune),
                                        contentDescription = stringResource(R.string.title_settings),
                                    )
                                }
                            }
                            if (api.isPinned) {
                                FocusIconButton(
                                    transparent = true, onClick = {
                                        onAction(HomeAction.RemovePin(api.name))
                                    }, modifier = if (settings == null) {
                                        Modifier
                                            .focusRequester(button1FocusRequester)
                                            .focusProperties {
                                                start = backgroundFocusRequester
                                                end = button2FocusRequester
                                            }
                                    } else {
                                        Modifier
                                            .focusRequester(button2FocusRequester)
                                            .focusProperties {
                                                start = button1FocusRequester
                                            }
                                    }) {
                                    Icon(
                                        painter = painterResource(R.drawable.keep),
                                        contentDescription = stringResource(R.string.favorite),
                                    )
                                }
                            }
                        }


                        /*Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .rounded()
                                .focusRequester(backgroundFocusRequester)
                                .focusProperties {
                                    end = button1FocusRequester
                                }
                                .combinedClickable(onClick = {
                                    if (isSelected) {
                                        onAction(HomeAction.SelectApi("None"))
                                    } else {
                                        onAction(HomeAction.SelectApi(api.name))
                                    }
                                    onAction(HomeAction.DismissDialog)
                                }, onLongClick = {
                                    if (api.isPinned) {
                                        onAction(HomeAction.RemovePin(api.name))
                                    } else {
                                        onAction(HomeAction.AddPin(api.name))
                                    }
                                })
                        ) {
                            if (isSelected) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_baseline_check_24),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            } else {
                                Spacer(modifier = Modifier.size(24.dp))
                            }
                            Text(
                                text = api.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onBackground
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(MaterialTheme.padding.medium)
                            )
                            Spacer(modifier = Modifier.weight(1.0f))
                            val settings =
                                (api.sourcePlugin?.let { PluginManager.plugins[it] } as? Plugin)?.openSettings
                            if (settings != null) {
                                val context = LocalContext.current
                                FocusIconButton(
                                    transparent = true,
                                    onClick = {
                                        settings(context)
                                    },
                                    modifier = Modifier
                                        .focusRequester(button1FocusRequester)
                                        .focusProperties {
                                            start = backgroundFocusRequester
                                            end = button2FocusRequester
                                        }) {
                                    Icon(
                                        painter = painterResource(R.drawable.tune),
                                        contentDescription = stringResource(R.string.title_settings),
                                    )
                                }
                            }
                            if (api.isPinned) {
                                FocusIconButton(
                                    transparent = true, onClick = {
                                        onAction(HomeAction.RemovePin(api.name))
                                    }, modifier = if (settings == null) {
                                        Modifier
                                            .focusRequester(button1FocusRequester)
                                            .focusProperties {
                                                start = backgroundFocusRequester
                                                end = button2FocusRequester
                                            }
                                    } else {
                                        Modifier
                                            .focusRequester(button2FocusRequester)
                                            .focusProperties {
                                                start = button1FocusRequester
                                            }
                                    }) {
                                    Icon(
                                        painter = painterResource(R.drawable.keep),
                                        contentDescription = stringResource(R.string.favorite),
                                    )
                                }
                            }*/

                    }
                }
            },
            title = {

            })
    }

    @Composable
    fun FilterSelection(
        filter: PersistentSet<TvType>,
        text: Int,
        types: PersistentList<TvType>,
        onAction: (HomeAction) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val selected = filter.contains(types[0])

        WhiteFilterChip(
            modifier = modifier,
            selected = selected,
            label = stringResource(text),
        ) {
            val newSelection = if (selected) {
                filter.removingAll(types)
            } else {
                filter.addingAll(types)
            }

            onAction(HomeAction.FilterByTypes(newSelection))
        }
    }
}