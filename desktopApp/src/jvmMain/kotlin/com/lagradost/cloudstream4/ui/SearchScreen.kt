package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.WhiteFilterChip
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_search
import com.lagradost.cloudstream4.providers.DesktopProviderRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(
    registry: DesktopProviderRegistry,
    libraryStore: LibraryStore,
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    focusSignal: Int,
    onOpenDetail: (apiName: String, url: String, title: String, posterUrl: String?) -> Unit,
) {
    val providers by registry.providers.collectAsState()
    val librarySnapshot by libraryStore.snapshot.collectAsState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf<String?>(null) } // null = all
    var selectedType by remember { mutableStateOf<TvType?>(null) } // null = all
    var isSearching by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<SearchResponse>>(emptyList()) }

    val posterSize = desktopPrefs.gridPosterSizeDp.get().coerceIn(120, 240).dp
    val showTitle = settings.ui.posterShowTitle.get()
    val showRating = settings.ui.posterShowRating.get()

    LaunchedEffect(focusSignal) {
        runCatching { focusRequester.requestFocus() }
    }

    fun executeSearch(targetQuery: String) {
        val trimmed = targetQuery.trim()
        if (trimmed.isEmpty()) return
        query = trimmed
        submittedQuery = trimmed
        libraryStore.addSearchQuery(trimmed)
        scope.launch {
            isSearching = true
            errorMessage = null
            val targetProviders = if (selectedProvider == null) {
                providers.map { it.api }
            } else {
                providers.filter { it.name == selectedProvider }.map { it.api }
            }
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val providerErrors = mutableListOf<String>()
                    val lists = kotlinx.coroutines.supervisorScope {
                        targetProviders.map { api ->
                            async(Dispatchers.IO) {
                                api.name to try {
                                    Result.success(api.search(trimmed, 1)?.items ?: api.search(trimmed).orEmpty())
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Result.failure(t)
                                }
                            }
                        }.awaitAll()
                    }
                    val combined = mutableListOf<SearchResponse>()
                    for ((name, res) in lists) {
                        res.onSuccess { combined += it }
                            .onFailure { err ->
                                providerErrors += "$name: ${err.message ?: err::class.simpleName}"
                            }
                    }
                    if (combined.isEmpty() && providerErrors.isNotEmpty()) {
                        error(providerErrors.joinToString("\n"))
                    }
                    Result.success(combined)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }
            isSearching = false
            outcome.onSuccess { list ->
                results = list
            }.onFailure { t ->
                errorMessage = t.message ?: "Search failed"
            }
        }
    }

    val filteredResults = remember(results, selectedType, selectedProvider) {
        results.filter { item ->
            (selectedProvider == null || item.apiName == selectedProvider) &&
                (selectedType == null || item.type == selectedType)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Search",
            subtitle = if (submittedQuery.isBlank()) {
                if (providers.size == 1) "1 active provider" else "${providers.size} active providers"
            } else {
                val noun = if (filteredResults.size == 1) "result" else "results"
                "${filteredResults.size} $noun for \"$submittedQuery\""
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BlackTextField(
                value = query,
                placeHolder = "Search movies, TV series, anime... (Ctrl+K)",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                onValueChange = { query = it },
            )
            WhiteButton(
                text = "Search",
                onClick = { executeSearch(query) },
            )
            if (query.isNotEmpty() || results.isNotEmpty()) {
                BlackButton(
                    text = "Clear",
                    onClick = {
                        query = ""
                        submittedQuery = ""
                        results = emptyList()
                        errorMessage = null
                    },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Provider & type filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                WhiteFilterChip(
                    selected = selectedProvider == null,
                    label = "All Providers",
                    onClick = { selectedProvider = null },
                )
            }
            items(providers, key = { it.name }) { entry ->
                WhiteFilterChip(
                    selected = selectedProvider == entry.name,
                    label = entry.name,
                    onClick = { selectedProvider = if (selectedProvider == entry.name) null else entry.name },
                )
            }
            item { Spacer(Modifier.width(8.dp)) }
            val commonTypes = listOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.Live)
            items(commonTypes, key = { it.name }) { type ->
                WhiteFilterChip(
                    selected = selectedType == type,
                    label = formatTvTypeBadge(type) ?: type.name,
                    onClick = { selectedType = if (selectedType == type) null else type },
                )
            }
        }

        if (librarySnapshot.searchHistory.isNotEmpty() && submittedQuery.isBlank() && !isSearching) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Recent Searches",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BlackButton(
                    text = "Clear History",
                    onClick = { libraryStore.clearSearchHistory() },
                )
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(librarySnapshot.searchHistory, key = { it }) { past ->
                    WhiteFilterChip(
                        selected = false,
                        label = past,
                        onClick = { executeSearch(past) },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        val currentError = errorMessage
        when {
            isSearching -> LoadingView("Searching \"$submittedQuery\"...", modifier = Modifier.weight(1f))
            currentError != null -> ErrorStateView(
                message = currentError,
                onRetry = { executeSearch(submittedQuery) },
                modifier = Modifier.weight(1f),
            )
            submittedQuery.isBlank() -> EmptyStateView(
                icon = Res.drawable.ic_nav_search,
                title = "Find something to watch",
                description = "Enter a title above to search movies, series, and anime across all loaded providers.",
                modifier = Modifier.weight(1f),
            )
            filteredResults.isEmpty() -> EmptyStateView(
                icon = Res.drawable.ic_nav_search,
                title = "No results found",
                description = "Try another keyword or clear your provider/type filters.",
                modifier = Modifier.weight(1f),
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = posterSize),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredResults, key = { "${it.apiName}::${it.url}" }) { item ->
                        val rating = item.score?.toDouble(10)?.takeIf { it > 0.0 }?.let { "%.1f".format(it) }
                        PosterCard(
                            title = item.name,
                            posterUrl = item.posterUrl,
                            subtitle = item.apiName,
                            badge = formatTvTypeBadge(item.type),
                            scoreText = rating,
                            showTitle = showTitle,
                            showRating = showRating,
                            width = null,
                            onClick = {
                                onOpenDetail(item.apiName, item.url, item.name, item.posterUrl)
                            },
                        )
                    }
                }
            }
        }
    }
}
