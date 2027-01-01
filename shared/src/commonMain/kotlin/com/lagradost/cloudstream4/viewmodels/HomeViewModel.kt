package com.lagradost.cloudstream4.viewmodels

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream4.Database
import com.lagradost.cloudstream4.compose.ImmutableHomePageList
import com.lagradost.cloudstream4.compose.ImmutableSearchResponse
import com.lagradost.cloudstream4.compose.SearchResponseAction
import com.lagradost.cloudstream4.compose.SearchResponseOperation
import com.lagradost.cloudstream4.state.ActionHandler
import com.lagradost.cloudstream4.state.DefaultEffectContainer
import com.lagradost.cloudstream4.state.DefaultStateContainer
import com.lagradost.cloudstream4.state.DerivedState
import com.lagradost.cloudstream4.state.EffectContainer
import com.lagradost.cloudstream4.state.FilterByQuery
import com.lagradost.cloudstream4.state.MultiActiveQuery
import com.lagradost.cloudstream4.state.SearchableData
import com.lagradost.cloudstream4.state.SearchableDataState
import com.lagradost.cloudstream4.state.SingleActiveQuery
import com.lagradost.cloudstream4.state.SortByMatching
import com.lagradost.cloudstream4.state.SortByName
import com.lagradost.cloudstream4.state.StateContainer
import com.lagradost.cloudstream4.state.UniqueItem
import com.lagradost.cloudstream4.state.sortByInt
import com.lagradost.cloudstream4.state.sortByLong
import com.lagradost.cloudstream4.state.sortByUuid
import com.lagradost.cloudstream4.viewmodels.HomeAction.AddPin
import com.lagradost.cloudstream4.viewmodels.HomeAction.DismissDialog
import com.lagradost.cloudstream4.viewmodels.HomeAction.Expand
import com.lagradost.cloudstream4.viewmodels.HomeAction.FilterByTypes
import com.lagradost.cloudstream4.viewmodels.HomeAction.LoadBookmarks
import com.lagradost.cloudstream4.viewmodels.HomeAction.LoadResumeWatching
import com.lagradost.cloudstream4.viewmodels.HomeAction.OpenApiDialog
import com.lagradost.cloudstream4.viewmodels.HomeAction.Reload
import com.lagradost.cloudstream4.viewmodels.HomeAction.RemovePin
import com.lagradost.cloudstream4.viewmodels.HomeAction.ResultAction
import com.lagradost.cloudstream4.viewmodels.HomeAction.SearchApi
import com.lagradost.cloudstream4.viewmodels.HomeAction.SelectApi
import com.lagradost.cloudstream4.viewmodels.HomeAction.SelectHero
import com.lagradost.cloudstream4.viewmodels.HomeEffect.ResultEffect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.collections.get
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid


@Immutable
data class ImmutableHero(
    /** Default to loading = true as we want to avoid showing it before it has fully loaded */
    val isLoading: Boolean = true,
    val hasLoaded: Boolean = false,
    val error: Throwable? = null,
    val response: ImmutableSearchResponse,
    override val uuid: Uuid = Uuid.random()
) : UniqueItem

/**
 * Remaps the order of bookmarks to a more natural sort order
 *
 * Watching, plan to watch, on-hold, dropped, completed
 * */
private val orderOfBookmarks = arrayOf(0, 4, 2, 3, 1)
const val BOOKMARK_COUNT: Int = 5

@Immutable
data class ImmutableBookmarkSet(
    val bookmarks: IntArray,
    val visibleOrder: PersistentList<Int>,
) : DerivedState<ImmutableBookmarkSet, ImmutableSearchResponse> {
    companion object {
        val zero = ImmutableBookmarkSet(IntArray(BOOKMARK_COUNT), visibleOrder = persistentListOf())
    }

    override fun clearing(): ImmutableBookmarkSet = zero

    override fun adding(value: ImmutableSearchResponse): ImmutableBookmarkSet {
        val index = value.bookmark ?: return this
        val newBookmarks = bookmarks.copyOf()
        newBookmarks[index] += 1
        return if (newBookmarks[index] == 1) {
            copy(
                bookmarks = newBookmarks,
                visibleOrder = visibleOrder.adding(index)
                    .sortedBy { orderOfBookmarks.getOrNull(it) ?: 0 }
                    .toPersistentList()
            )
        } else {
            copy(bookmarks = newBookmarks)
        }
    }

    override fun removing(value: ImmutableSearchResponse): ImmutableBookmarkSet {
        val index = value.bookmark ?: return this
        val newBookmarks = bookmarks.copyOf()
        newBookmarks[index] -= 1
        return if (newBookmarks[index] == 0) {
            copy(bookmarks = newBookmarks, visibleOrder = visibleOrder.removing(index))
        } else {
            copy(bookmarks = newBookmarks)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val other = other as? ImmutableBookmarkSet ?: return false
        return bookmarks.contentEquals(other.bookmarks)
    }

    override fun hashCode(): Int {
        return bookmarks.contentHashCode()
    }
}

@Immutable
data class ImmutableResponsePopup(
    val response: ImmutableSearchResponse,
    val isLoading: Boolean,
    val error: Throwable? = null,
)

@Immutable
data class HomeState(
    val popup: ImmutableResponsePopup? = null,
    val accountIndex: Int = 0,
    val activeApi: String? = null,
    val activeApiUrl: String? = null,
    val isLoading: Boolean = true,
    val error: Throwable? = null,
    val errorDialog: Throwable? = null,
    val bookmarksActive: PersistentSet<Int> = persistentSetOf(),
    /** account -> Item id -> response */
    val bookmarks: PersistentMap<Int, SearchableDataState<Int, ImmutableSearchResponse, ImmutableBookmarkSet>> = persistentMapOf(),
    /*SearchableData<Int, ImmutableBookmarkRow> = SearchableData.from(
           data = persistentMapOf(),
           sortedBy = sortByInt { orderOfBookmarks.getOrNull(it.internalId) ?: it.internalId },
           filteredBy = { it.row.data.isNotEmpty() }
       )*/
    /** account -> Item id -> response */
    val continueWatching: PersistentMap<Int, SearchableData<Int, ImmutableSearchResponse>> = persistentMapOf(),
    /* = SearchableData.from(
            data = persistentMapOf(),
            sortedBy = sortByLong { -(it.updateTime ?: 0L) },
            filteredBy = null
        )*/
    /**
     * Hero uuid -> hero, this uuid is transient and not related to the response
     * so we use it for randomization
     * */
    val hero: SearchableData<Uuid, ImmutableHero> = SearchableData.from(
        data = persistentMapOf(),
        /** Sorted by here automatically randomize the items **/
        sortedBy = sortByUuid { it.uuid },
        filteredBy = null
    ),
    val rows: SearchableData<String, ImmutableHomePageList> = SearchableData.from(
        data = persistentMapOf(),
        sortedBy = sortByInt { it.order },
        filteredBy = { it.isEnabled }
    ),
    /**
     * What rows we have requested for this homepage, this is a subset of rowsTotal
     * */
    val rowsRequested: PersistentSet<String> = persistentSetOf(),
    /**
     * What rows we have removed in total, useful for tracking if we should change
     */
    val rowsRemoved: PersistentSet<String> = persistentSetOf(),
    val rowsOrdered: PersistentList<Pair<String, String>> = persistentListOf(),
    val selectAPIDialog: SelectAPIDialog? = null,
)


object SortByPin : Comparator<ImmutableAPI> {
    private val sortByName: SortByName<ImmutableAPI> = SortByName { it.name }
    override fun compare(
        p0: ImmutableAPI?,
        p1: ImmutableAPI?
    ): Int {
        if (p0 == p1) return 0
        if (p0 == null) return -1
        if (p1 == null) return 1

        return if (p0.isPinned == p1.isPinned) {
            sortByName.compare(p0, p1)
        } else if (p0.isPinned) {
            -1
        } else {
            1
        }
    }
}

class SortQueryPin(val query: String) : Comparator<ImmutableAPI> {
    private val sortByMatching: SortByMatching<ImmutableAPI> = SortByMatching(query) { it.name }
    override fun compare(
        p0: ImmutableAPI?,
        p1: ImmutableAPI?
    ): Int {
        if (p0 == p1) return 0
        if (p0 == null) return -1
        if (p1 == null) return 1

        return if (p0.isPinned == p1.isPinned) {
            sortByMatching.compare(p0, p1)
        } else if (p0.isPinned) {
            -1
        } else {
            1
        }
    }
}

@Immutable
data class DerivedMainAPIState(
    private val countOfTypes: IntArray = IntArray(TvType.entries.size),
) : DerivedState<DerivedMainAPIState, ImmutableAPI> {
    fun containsType(type: TvType): Boolean = countOfTypes[type.ordinal] > 0

    companion object {
        val zero = DerivedMainAPIState()
    }

    override fun adding(value: ImmutableAPI): DerivedMainAPIState {
        val newCountOfTypes = countOfTypes.copyOf()
        for (type in value.supportedTypes) {
            newCountOfTypes[type.ordinal] += 1
        }
        return copy(countOfTypes = newCountOfTypes)
    }

    override fun clearing(): DerivedMainAPIState = zero

    override fun removing(value: ImmutableAPI): DerivedMainAPIState {
        val newCountOfTypes = countOfTypes.copyOf()
        for (type in value.supportedTypes) {
            newCountOfTypes[type.ordinal] -= 1
        }
        return copy(countOfTypes = newCountOfTypes)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DerivedMainAPIState
        return countOfTypes.contentEquals(other.countOfTypes)
    }

    override fun hashCode(): Int {
        return countOfTypes.contentHashCode()
    }
}

@Immutable
data class FilterMainPageAPI(
    val tvTypes: PersistentSet<TvType> = TvType.entries.toSet().toPersistentSet(),
    val query: FilterByQuery<ImmutableAPI> = FilterByQuery("") { it.name },
) : Function1<ImmutableAPI, Boolean> {
    override fun invoke(api: ImmutableAPI): Boolean = api.hasMainPage &&
            query(api) &&
            /** Filter by type */
            (api.isPinned || if (api.supportedTypes.isEmpty()) {
                /**
                 * This is a strange edge-case, but if no tv-types are recognized they
                 * automatically should be treated as "Other" to avoid always filtering them
                 */
                tvTypes.contains(TvType.Others)
            } else {
                api.supportedTypes.any(tvTypes::contains)
            })
}

@Immutable
data class SelectAPIDialog(
    val data: SearchableDataState<Uuid, ImmutableAPI, DerivedMainAPIState>,
    val filter: FilterMainPageAPI,
)

@Immutable
sealed class HomeAction {
    data class ResultAction(val data: SearchResponseAction) : HomeAction()
    data class SetBookmark(val response: ImmutableSearchResponse) : HomeAction()
    data class RemoveWatching(val response: ImmutableSearchResponse) : HomeAction()
    data class SelectApi(val apiName: String?) : HomeAction()
    data class RemovePin(val name: String) : HomeAction()
    data class AddPin(val name: String) : HomeAction()
    data class Expand(val rowName: String) : HomeAction()
    data class SelectHero(val uuid: Uuid) : HomeAction()
    object DismissDialog : HomeAction()
    object Reload : HomeAction()
    object LoadResumeWatching : HomeAction()
    object LoadBookmarks : HomeAction()
    object OpenApiDialog : HomeAction()
    data class SearchApi(val query: String) : HomeAction()
    data class FilterByTypes(val types: PersistentSet<TvType>) : HomeAction()
    data class SetBookmarkSet(val internalIds: PersistentSet<Int>) : HomeAction()
}

sealed class HomeEffect {
    data class Error(val error: Throwable) : HomeEffect()
    data class ResultEffect(val data: SearchResponseAction) : HomeEffect()
}


fun <K, T> PersistentMap<K, T>.edit(key: K, builder: T.() -> T): PersistentMap<K, T> {
    val value = this[key] ?: return this
    return putting(key, builder(value))
}

data class ImmutableAPI(
    val name: String,
    val sourcePlugin: String? = null,
    val language: String,
    val supportedTypes: PersistentSet<TvType>,
    val isPinned: Boolean,
    val hasMainPage: Boolean,
    override val uuid: Uuid = Uuid.random()
) : UniqueItem

@OptIn(FlowPreview::class)
class HomeViewModel(val repository: PlatformRepository, val db: Database) :
    ViewModel(),
    StateContainer<HomeState> by DefaultStateContainer(HomeState()),
    EffectContainer<HomeEffect> by DefaultEffectContainer(), ActionHandler<HomeAction> {
    private val homepageQuery = SingleActiveQuery(Dispatchers.IO)
    private val heroDispatcher = MultiActiveQuery<Uuid>(Dispatchers.IO)
    private val bookmarkDispatcher = SingleActiveQuery(Dispatchers.IO)
    private val resumeDispatcher = SingleActiveQuery(Dispatchers.IO)
    private val previewDispatcher = SingleActiveQuery(Dispatchers.IO)

    override fun onAction(action: HomeAction) {
        when (action) {
            is HomeAction.RemoveWatching -> {
                repository.continueWatching.set(
                    state.value.accountIndex,
                    action.response.id ?: return,
                    null,
                )
            }

            LoadBookmarks -> {
                viewModelScope.launch(Dispatchers.IO) {
                    loadBookmarks()
                }
            }

            LoadResumeWatching -> {
                viewModelScope.launch(Dispatchers.IO) {
                    loadResumeWatching()
                }
            }

            is Expand -> {
                // It must both exist and not be loading
                val currentState = state.value.rows[action.rowName]
                if (currentState == null || currentState.isLoading) {
                    return
                }
                viewModelScope.launch(Dispatchers.IO) {
                    expandRow(action.rowName)
                }
            }

            is SelectApi -> {
                /** Invalid api name -> None */
                if (action.apiName.isNullOrBlank() || action.apiName.equals("none", true)) {
                    db.account.home.selectedApi.set(action.apiName ?: "None")
                    viewModelScope.launch(Dispatchers.IO) {
                        loadNonePage()
                    }
                    return
                }
                db.account.home.selectedApi.set(action.apiName)
                viewModelScope.launch(Dispatchers.IO) {
                    loadHomepage(action.apiName)
                }
            }

            is ResultAction -> {
                resultAction(action.data)
            }

            is SelectHero -> {
                /** Sanity check */
                if (!state.value.hero.data.containsKey(action.uuid)) {
                    return
                }
                viewModelScope.launch(Dispatchers.IO) {
                    loadHero(action.uuid)
                }
            }

            DismissDialog -> {
                updateState { copy(selectAPIDialog = null, errorDialog = null, popup = null) }
            }

            Reload -> {
                onAction(SelectApi(state.value.activeApi))
            }

            OpenApiDialog -> {
                val apis = repository.getAllApis(db)
                val filter = FilterMainPageAPI(tvTypes = db.account.home.selectedTvTypes.get())
                val data = SearchableDataState.from(
                    state = DerivedMainAPIState.zero,
                    data = apis.associateBy { it.uuid }.toPersistentMap(),
                    sortedBy = SortByPin,
                    filteredBy = filter,
                )
                updateState {
                    copy(selectAPIDialog = SelectAPIDialog(data = data, filter = filter))
                }
            }

            is FilterByTypes -> {
                db.account.home.selectedTvTypes.set(action.types)
                updateState {
                    if (selectAPIDialog == null) {
                        this
                    } else {
                        val newFilter = selectAPIDialog.filter.copy(tvTypes = action.types)
                        copy(
                            selectAPIDialog = selectAPIDialog.copy(
                                data = selectAPIDialog.data.filteringBy(newFilter),
                                filter = newFilter
                            )
                        )
                    }
                }
            }

            is AddPin -> {
                updatePin {
                    adding(action.name)
                }
            }

            is RemovePin -> {
                updatePin {
                    removing(action.name)
                }
            }

            is SearchApi -> {
                updateState {
                    if (selectAPIDialog == null) {
                        this
                    } else {
                        val newFilter = selectAPIDialog.filter.copy(
                            query = selectAPIDialog.filter.query.update(action.query)
                        )
                        copy(
                            selectAPIDialog = selectAPIDialog.copy(
                                data = selectAPIDialog.data.searchBy(
                                    if (action.query.isBlank()) {
                                        SortByPin
                                    } else {
                                        SortQueryPin(action.query)
                                    }, newFilter = newFilter
                                ),
                                filter = newFilter
                            )
                        )
                    }
                }
            }

            is HomeAction.SetBookmarkSet -> {
                if (state.value.bookmarksActive == action.internalIds) {
                    return
                }
                db.account.home.homeBookmarkedLastList.set(action.internalIds.toIntArray())
            }

            is HomeAction.SetBookmark -> {
                val account = state.value.accountIndex
                val id = action.response.id ?: return
                repository.bookmarks.set(account, id, action.response)
                /** We do a fast update here, to inform of the new UI before flow */
                updateState {
                    if (popup?.response?.id == id) {
                        copy(popup = popup.copy(response = popup.response.copy(bookmark = action.response.bookmark)))
                    } else {
                        this
                    }
                }
            }
        }
    }

    fun resultAction(action: SearchResponseAction) {
        when (action.operation) {
            SearchResponseOperation.Open, SearchResponseOperation.Play, SearchResponseOperation.OpenInBrowser -> {
                viewModelScope.launch {
                    postEffect {
                        ResultEffect(action)
                    }
                }
            }

            SearchResponseOperation.Metadata -> {
                if (action.response.id != null) {
                    updateState {
                        copy(
                            popup = ImmutableResponsePopup(
                                response = action.response.copy(
                                    bookmark = getBookmarkStatus(
                                        bookmarks,
                                        accountIndex,
                                        action.response.id
                                    )
                                ),
                                isLoading = false,
                                error = null
                            )
                        )
                    }
                } else {
                    viewModelScope.launch(Dispatchers.IO) {
                        loadPreview(action.response)
                    }
                }
            }
        }
    }

    private suspend fun loadPreview(response: ImmutableSearchResponse) = previewDispatcher.launch {
        updateState {
            copy(
                popup = ImmutableResponsePopup(
                    response = response,
                    isLoading = true,
                    error = null
                )
            )
        }

        val api = repository.getApi(response.apiName)?.let(::ImmutableAPIRepository)

        if (api == null) {
            updateState {
                copy(
                    popup = ImmutableResponsePopup(
                        response = response,
                        isLoading = false,
                        error = ErrorLoadingException("API ${response.apiName} not loaded")
                    )
                )
            }
            return@launch
        }

        api.load(response.url).onFailure { error ->
            updateState {
                copy(
                    popup = ImmutableResponsePopup(
                        response = response,
                        isLoading = false,
                        error = error
                    )
                )
            }
        }.onSuccess { newResponse ->
            updateState {
                copy(
                    popup = ImmutableResponsePopup(
                        response = newResponse.copy(
                            bookmark = getBookmarkStatus(bookmarks, accountIndex, newResponse.id)
                        ),
                        isLoading = false,
                        error = null
                    )
                )
            }
        }
    }

    private fun getBookmarkStatus(
        bookmarks: PersistentMap<Int, SearchableDataState<Int, ImmutableSearchResponse, ImmutableBookmarkSet>>,
        accountIndex: Int?,
        id: Int?
    ): Int? = id?.let { id ->
        bookmarks[accountIndex]?.data[id]?.bookmark ?: BOOKMARK_COUNT
    }

    private fun updatePin(updater: PersistentSet<String>.() -> PersistentSet<String>) {
        val pinnedSet = updater(db.general.pinnedProviders.get())
        db.general.pinnedProviders.set(pinnedSet)
        updateState {
            copy(
                selectAPIDialog = selectAPIDialog?.copy(
                    data = selectAPIDialog.data.setTo(
                        newData = selectAPIDialog.data.data.mapValues { (_, value) ->
                            value.copy(isPinned = pinnedSet.contains(value.name))
                        }.toPersistentMap()
                    )
                )
            )
        }
    }

    fun setBookmarks(newBookmarksActive: PersistentSet<Int>) {
        updateState {
            if (bookmarksActive == newBookmarksActive) {
                this
            } else {
                copy(
                    bookmarksActive = newBookmarksActive,
                    bookmarks = bookmarks.mutate { edit ->
                        for ((key, value) in bookmarks) {
                            edit[key] = value.filteringBy(
                                newFilter = { it.bookmark != null && newBookmarksActive.contains(it.bookmark) }
                            )
                        }
                    })
            }
        }
    }

    init {
        /** When we select an account, update everything */
        viewModelScope.launch(Dispatchers.IO) {
            db.general.accountIndex.changes().distinctUntilChanged()
                .collect { index ->
                    updateState {
                        copy(accountIndex = index, isLoading = true)
                    }
                    onAction(SelectApi(db.account.home.selectedApi.get()))
                    onAction(LoadBookmarks)
                    onAction(LoadResumeWatching)
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            db.account.home.homeBookmarkedLastList.changes().collect { newBookmarksActive ->
                setBookmarks(newBookmarksActive.toSet().toPersistentSet())
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    repository.reloadHomepage.receive()
                    onAction(Reload)
                } catch (_: Throwable) {
                    break
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            repository.bookmarks.flow.debounce(200.milliseconds).distinctUntilChanged()
                .collect { newItems ->
                    updateState {
                        copy(
                            bookmarks = bookmarks.mutate { edit ->
                                val tooMany = edit.keys.subtract(newItems.keys)
                                for (key in tooMany) {
                                    edit.remove(key)
                                }
                                for ((key, value) in newItems) {
                                    edit[key] = edit.getOrPut(key) {
                                        SearchableDataState.from(
                                            data = persistentMapOf(),
                                            state = ImmutableBookmarkSet.zero,
                                            sortedBy = sortByLong { -(it.updateTime ?: 0L) },
                                            filteredBy = {
                                                it.bookmark != null && bookmarksActive.contains(
                                                    it.bookmark
                                                )
                                            }
                                        )
                                    }.setTo(value)
                                }
                            }
                        )
                    }
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            repository.continueWatching.flow.debounce(200.milliseconds).distinctUntilChanged()
                .collect { items ->
                    updateState {
                        copy(
                            continueWatching = continueWatching.mutate { edit ->
                                val tooMany = edit.keys.subtract(items.keys)
                                for (key in tooMany) {
                                    edit.remove(key)
                                }
                                for ((key, value) in items) {
                                    edit[key] = edit.getOrPut(key) {
                                        SearchableData.from(
                                            data = persistentMapOf(),
                                            sortedBy = sortByLong { -(it.updateTime ?: 0L) },
                                        )
                                    }.setTo(value)
                                }
                            }
                        )
                    }
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            db.account.home.removedRows.changes().debounce(200.milliseconds).distinctUntilChanged()
                .collect { newRowsRemoved ->
                    val currentState = state.value
                    val apiName = currentState.activeApi
                    /**
                     * To avoid double requests to SelectApi, we dedup some requests
                     * */
                    if (currentState.rowsRemoved == newRowsRemoved
                        || apiName == null
                        || currentState.isLoading
                        || currentState.accountIndex != db.general.accountIndex.get()
                    ) {
                        return@collect
                    }
                    val newRowsRemoved = newRowsRemoved.toPersistentSet()
                    val api = repository.getApi(apiName)

                    if (api != null &&
                        /**
                         * If we did not request this row, but it is now revealed,
                         * then reload the homepage
                         * */
                        api.mainPage.any { page ->
                            !currentState.rowsRequested.contains(page.name) &&
                                    !newRowsRemoved.contains("$apiName/${page.name}")
                        }
                    ) {
                        /**
                         * To avoid weird reorder logic we just reload the entire
                         * thing with the rows included
                         * */
                        onAction(SelectApi(apiName))
                    } else {
                        /**
                         * Otherwise we can just toggle the rows affected
                         * */
                        updateState {
                            copy(
                                rowsRemoved = newRowsRemoved,
                                rows = rows.setTo(rows.data.mutate { values ->
                                    for ((key, value) in values) {
                                        val isEnabled =
                                            !newRowsRemoved.contains("${value.apiName}/${value.name}")
                                        if (isEnabled != value.isEnabled) {
                                            values[key] = value.copy(isEnabled = isEnabled)
                                        }
                                    }
                                })
                            )
                        }
                    }
                }
        }
    }

    private suspend fun loadHero(uuid: Uuid) = heroDispatcher.launchWithoutCancel(uuid) {
        val currentHero = state.value.hero[uuid] ?: return@launchWithoutCancel
        if (currentHero.hasLoaded) {
            return@launchWithoutCancel
        }
        val api = repository.getApi(currentHero.response.apiName)?.let(::ImmutableAPIRepository)
            ?: return@launchWithoutCancel
        updateState {
            copy(hero = hero.updating(uuid) {
                copy(isLoading = true)
            })
        }
        api.load(currentHero.response.url).onFailure { error ->
            updateState {
                copy(hero = hero.updating(uuid) {
                    copy(
                        error = error,
                        isLoading = false,
                        /** hasLoaded = true is not strictly true, but prevents glitchy loading */
                        hasLoaded = true
                    )
                })
            }
        }.onSuccess { response ->
            updateState {
                copy(hero = hero.updating(uuid) {
                    copy(error = null, hasLoaded = true, isLoading = false, response = response)
                })
            }
        }
    }

    private suspend fun loadNonePage() = homepageQuery.launch {
        heroDispatcher.cancelAll()
        updateState {
            copy(
                rowsOrdered = persistentListOf(),
                rowsRequested = persistentSetOf(),
                activeApi = null,
                activeApiUrl = null,
                isLoading = false,
                error = null,
                errorDialog = null,
                rows = rows.clearing(),
                hero = hero.clearing(),
            )
        }
    }

    private suspend fun loadHomepage(apiName: String) = homepageQuery.launch {
        updateState {
            copy(
                rowsRequested = persistentSetOf(),
                hero = hero.clearing(),
                activeApi = apiName,
                activeApiUrl = null,
                isLoading = true,
                error = null,
                errorDialog = null,
                rows = rows.clearing()
            )
        }

        /**
         * We can cancel all hero dispatches,
         * as those are irrelevant to us now
         * */
        heroDispatcher.cancelAll()

        val api =
            repository.getApi(apiName)?.let(::ImmutableAPIRepository) ?: return@launch showNoApi(
                apiName
            )

        val pages = api.api.mainPage
        val rowsRemoved = db.account.home.removedRows.get().toPersistentSet()
        val rowsOrdered = pages.map { it.name }
        val rowsRequested =
            rowsOrdered.filter { !rowsRemoved.contains("$apiName/$it") }.toPersistentSet()

        val requestedOrderedRows = if (rowsOrdered.size > 1) {
            rowsOrdered.map { apiName to it }.toPersistentList()
        } else {
            persistentListOf()
        }
        val mainUrl = api.api.mainUrl
        updateState {
            copy(
                activeApiUrl = if (mainUrl.startsWith("https://")) {
                    mainUrl
                } else {
                    null
                },
                rowsRequested = rowsRequested,
                rowsOrdered = requestedOrderedRows,
                rowsRemoved = rowsRemoved
            )
        }

        api.loadHomepage(rowsRequested).onFailure { error ->
            // If this was canceled then do nothing
            if (!currentCoroutineContext().isActive) {
                return@launch
            }
            updateState {
                copy(
                    error = error,
                    errorDialog = error,
                    isLoading = false
                )
            }
        }.onSuccess { items ->
            // For the first page we actually define how they should be rendered
            // As expansion should *never* add rows after the first load
            val removedRows = db.account.home.removedRows.get().toPersistentSet()

            val orderedResponses =
                items.asSequence().filterNotNull().flatMapIndexed { index, response ->
                    response.items.map { item ->
                        item.name to ImmutableHomePageList(
                            name = item.name,
                            page = 1,
                            hasNext = response.hasNext,
                            isHorizontalImages = item.isHorizontalImages,
                            isLoading = false,
                            items = item.list.map(ImmutableSearchResponse::from).toPersistentList(),
                            order = index,
                            apiName = apiName,
                            isEnabled = !removedRows.contains("$apiName/${item.name}")
                        )
                    }
                }.toMap().toPersistentMap() // This keeps the order but de-duplicates the keys

            val items = orderedResponses.values
                .flatMap { responseList -> responseList.items }
                /**
                 * Some rows may include the item twice,
                 * so we dedup by url as url should be unique to a single item
                 * */
                .distinctBy { response -> response.url }
                .map { response -> ImmutableHero(response = response) }
                .associateBy { hero -> hero.uuid }
                .toPersistentMap()

            /**
             * Keep the same ordering by inserting in this order
             */
            val newRowsOrdered =
                requestedOrderedRows.addingAll(orderedResponses.keys.map { apiName to it }
                    .filter { !requestedOrderedRows.contains(it) })

            updateState {
                copy(
                    rowsOrdered = newRowsOrdered,
                    rowsRemoved = removedRows,
                    isLoading = false,
                    error = null,
                    errorDialog = null,
                    rows = rows.setTo(orderedResponses),
                    hero = hero.setTo(items)
                )
            }
        }
    }

    private suspend fun loadBookmarks() = bookmarkDispatcher.launch {
        repository.bookmarks.notifyLoadAccount(state.value.accountIndex)
    }

    private suspend fun loadResumeWatching() = resumeDispatcher.launch {
        repository.continueWatching.notifyLoadAccount(state.value.accountIndex)
    }

    private suspend fun expandRow(name: String) = homepageQuery.launch {
        val state = this@HomeViewModel.state.value
        val apiName = state.activeApi ?: return@launch
        val activeList = state.rows[name] ?: return@launch
        if (!activeList.hasNext) return@launch
        updateState {
            copy(rows = rows.updating(name) {
                copy(isLoading = true)
            })
        }
        val api =
            repository.getApi(apiName)?.let(::ImmutableAPIRepository) ?: return@launch showNoApi(
                apiName
            )

        val nextPage = activeList.page + 1

        api.loadHomepage(nextPage, name).onFailure { error ->
            // If this was canceled then do nothing
            if (!currentCoroutineContext().isActive) {
                return@launch
            }
            postEffect {
                HomeEffect.Error(error)
            }
            updateState {
                if (activeApi != apiName) return@updateState this // Sanity check

                copy(rows = rows.updating(name) {
                    copy(isLoading = false, hasNext = false)
                })
            }
        }.onSuccess { response ->
            // If page > 1 then we only append to the end
            updateState {
                if (activeApi != apiName) return@updateState this // Sanity check
                copy(isLoading = false, error = null, errorDialog = null, rows = rows.setTo(rows.data.mutate { edit ->
                    var containsTheRequest = false
                    response.forEach { list ->
                        list?.items?.forEach { item ->
                            containsTheRequest = containsTheRequest || item.name == name

                            // Give a warning here? This is inside a updateState so it is a bad idea to push an effect :/
                            val current = edit[item.name] ?: return@forEach

                            // Give a warning if (page != current.page + 1) ? This is caused by bad extension code
                            edit[item.name] = current.copy(
                                page = nextPage,
                                hasNext = list.hasNext,
                                isLoading = false,
                                // The old behavior did distinct here, the new behavior just adds it here
                                // as it makes it more consistent for extension devs, they should not rely on this behavior
                                //
                                // This ImmutableSearchResponse::from can be moved out of the updateState, but it should not be an issue
                                items = current.items.addingAll(
                                    item.list.map(
                                        ImmutableSearchResponse::from
                                    )
                                )
                            )
                        }
                    }

                    // Just in case the item does not contain it, mark it as a failure to prevent more requests
                    if (!containsTheRequest) {
                        edit[name]?.let { current ->
                            edit[name] = current.copy(hasNext = false, isLoading = false)
                        }
                    }
                }))
            }
        }
    }

    fun showNoApi(apiName: String) = updateState {
        val error = ErrorLoadingException("API $apiName not loaded")
        copy(
            activeApi = apiName,
            isLoading = false,
            error = error,
            errorDialog = error
        )
    }
}