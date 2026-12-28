package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.data.WatchStatus
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_chevron_down
import com.lagradost.cloudstream4.desktop.generated.resources.ic_movie
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_home
import com.lagradost.cloudstream4.desktop.generated.resources.ic_play
import com.lagradost.cloudstream4.desktop.generated.resources.ic_refresh
import com.lagradost.cloudstream4.providers.DesktopProviderRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

@Composable
fun HomeScreen(
    registry: DesktopProviderRegistry,
    libraryStore: LibraryStore,
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    refreshSignal: Int,
    onOpenDetail: (apiName: String, url: String, title: String, posterUrl: String?) -> Unit,
    onNotify: (String) -> Unit,
) {
    val providers by registry.providers.collectAsState()
    val librarySnapshot by libraryStore.snapshot.collectAsState()
    var selectedProviderName by remember {
        mutableStateOf(
            desktopPrefs.defaultProviderName.get().takeIf { it.isNotBlank() }
                ?: providers.firstOrNull()?.name
                ?: "TMDB Discovery"
        )
    }
    val activeProvider: MainAPI = remember(providers, selectedProviderName) {
        providers.firstOrNull { it.name == selectedProviderName }?.api
            ?: providers.first().api
    }

    var feedState by remember { mutableStateOf<LoadState<List<HomePageList>>>(LoadState.Loading) }
    var providerMenuOpen by remember { mutableStateOf(false) }
    var localRefresh by remember { mutableStateOf(0) }

    val showHero = desktopPrefs.showHeroBanner.get()
    val posterWidth = desktopPrefs.gridPosterSizeDp.get().coerceIn(120, 240).dp
    val showTitle = settings.ui.posterShowTitle.get()
    val showRating = settings.ui.posterShowRating.get()

    LaunchedEffect(activeProvider, refreshSignal, localRefresh) {
        if (!activeProvider.hasMainPage) {
            feedState = LoadState.Success(emptyList())
            return@LaunchedEffect
        }
        feedState = LoadState.Loading
        val result = withContext(Dispatchers.IO) {
            try {
                val pages = activeProvider.mainPage.take(6).ifEmpty {
                    listOf(com.lagradost.cloudstream3.MainPageData("", "", false))
                }
                val collected = mutableListOf<HomePageList>()
                var lastError: Throwable? = null
                if (activeProvider.sequentialMainPage) {
                    for (entry in pages) {
                        try {
                            val resp = activeProvider.getMainPage(
                                1,
                                MainPageRequest(entry.name, entry.data, entry.horizontalImages),
                            )
                            collected += resp?.items.orEmpty()
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            lastError = t
                        }
                    }
                } else {
                    val results = kotlinx.coroutines.supervisorScope {
                        pages.map { entry ->
                            async(Dispatchers.IO) {
                                try {
                                    Result.success(
                                        activeProvider.getMainPage(
                                            1,
                                            MainPageRequest(entry.name, entry.data, entry.horizontalImages),
                                        )
                                    )
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    Result.failure(t)
                                }
                            }
                        }.map { it.await() }
                    }
                    for (r in results) {
                        r.onSuccess { resp -> collected += resp?.items.orEmpty() }
                            .onFailure { lastError = it }
                    }
                }
                val failure = lastError
                if (collected.isEmpty() && failure != null) {
                    throw failure
                }
                Result.success(collected.filter { it.list.isNotEmpty() }.distinctBy { it.name })
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
        feedState = result.fold(
            onSuccess = { LoadState.Success(it) },
            onFailure = { LoadState.Error(it.message ?: "Failed to load feed from ${activeProvider.name}") },
        )
    }

    val sections = (feedState as? LoadState.Success)?.data.orEmpty()
    val featuredItem: SearchResponse? = remember(sections) {
        sections.firstOrNull { it.list.isNotEmpty() }?.list?.firstOrNull()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Home",
            subtitle = activeProvider.name,
            actions = {
                Box {
                    Surface(
                        shape = RoundedCornerShape(DesktopTokens.RadiusControl),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(DesktopTokens.RadiusControl))
                            .clickable { providerMenuOpen = true },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = activeProvider.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                painter = painterResource(Res.drawable.ic_chevron_down),
                                contentDescription = "Switch provider",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = providerMenuOpen,
                        onDismissRequest = { providerMenuOpen = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        providers.forEach { entry ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(DesktopTokens.Space2),
                                    ) {
                                        Text(entry.name)
                                        StatusPill(entry.badge)
                                    }
                                },
                                onClick = {
                                    selectedProviderName = entry.name
                                    desktopPrefs.defaultProviderName.set(entry.name)
                                    providerMenuOpen = false
                                },
                            )
                        }
                    }
                }
                SmallIconActionButton(
                    icon = Res.drawable.ic_refresh,
                    contentDescription = "Refresh home",
                    onClick = { localRefresh++ },
                )
            },
        )

        when (val state = feedState) {
            LoadState.Idle, LoadState.Loading -> {
                LoadingPosterGrid(posterWidth = posterWidth, modifier = Modifier.weight(1f))
            }

            is LoadState.Error -> {
                ErrorStateView(
                    message = state.message,
                    onRetry = { localRefresh++ },
                    modifier = Modifier.weight(1f),
                )
            }

            is LoadState.Success -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = DesktopTokens.Space8),
                    verticalArrangement = Arrangement.spacedBy(DesktopTokens.Space6),
                ) {
                    if (showHero && featuredItem != null) {
                        item(key = "hero") {
                            FeaturedHeroCard(
                                item = featuredItem,
                                isSaved = libraryStore.getItem(
                                    libraryStore.itemId(featuredItem.apiName, featuredItem.url)
                                ) != null,
                                onViewDetails = {
                                    onOpenDetail(
                                        featuredItem.apiName,
                                        featuredItem.url,
                                        featuredItem.name,
                                        featuredItem.posterUrl,
                                    )
                                },
                                onToggleLibrary = {
                                    val id = libraryStore.itemId(featuredItem.apiName, featuredItem.url)
                                    if (libraryStore.getItem(id) != null) {
                                        libraryStore.removeItem(id)
                                        onNotify("Removed from Library")
                                    } else {
                                        libraryStore.setWatchStatus(
                                            apiName = featuredItem.apiName,
                                            url = featuredItem.url,
                                            title = featuredItem.name,
                                            type = featuredItem.type?.name ?: "Movie",
                                            posterUrl = featuredItem.posterUrl,
                                            year = null,
                                            score = featuredItem.score?.toDouble(10),
                                            status = WatchStatus.PlanToWatch,
                                        )
                                        onNotify("Added ${featuredItem.name} to Library")
                                    }
                                },
                            )
                        }
                    }

                    if (librarySnapshot.history.isNotEmpty()) {
                        item(key = "continue-watching") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Continue Watching",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                                Spacer(Modifier.height(12.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 24.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    items(
                                        librarySnapshot.history.take(12),
                                        key = { "${it.itemId}::${it.episodeKey.orEmpty()}" }
                                    ) { entry ->
                                        PosterCard(
                                            title = entry.title,
                                            posterUrl = entry.posterUrl,
                                            subtitle = entry.episodeLabel ?: entry.apiName,
                                            badge = "Resume",
                                            showTitle = showTitle,
                                            showRating = false,
                                            width = posterWidth,
                                            onClick = {
                                                onOpenDetail(entry.apiName, entry.url, entry.title, entry.posterUrl)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (sections.isEmpty()) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Res.drawable.ic_nav_home,
                                title = "No feed items",
                                description = "${activeProvider.name} returned no home page sections.",
                                actionLabel = "Refresh",
                                onAction = { localRefresh++ },
                            )
                        }
                    } else {
                        items(sections, key = { it.name }) { section ->
                            SectionCarousel(
                                title = section.name,
                                items = section.list,
                                posterWidth = posterWidth,
                                showTitle = showTitle,
                                showRating = showRating,
                                onItemClick = { item ->
                                    onOpenDetail(item.apiName, item.url, item.name, item.posterUrl)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedHeroCard(
    item: SearchResponse,
    isSaved: Boolean,
    onViewDetails: () -> Unit,
    onToggleLibrary: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = DesktopTokens.PageGutter),
        shape = RoundedCornerShape(DesktopTokens.RadiusCard),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(DesktopTokens.BorderWidth, MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(DesktopTokens.Space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesktopTokens.Space6),
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(DesktopTokens.RadiusControl))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (!item.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_movie),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp).align(Alignment.Center),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(DesktopTokens.Space2),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    formatTvTypeBadge(item.type)?.let { StatusPill(it) }
                    item.score?.toDouble(10)?.takeIf { it > 0.0 }?.let {
                        Surface(
                            shape = RoundedCornerShape(DesktopTokens.RadiusSmall),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            RatingLabel(
                                scoreText = "%.1f".format(it),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = item.apiName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(DesktopTokens.Space1))
                Row(horizontalArrangement = Arrangement.spacedBy(DesktopTokens.Space2)) {
                    WhiteButton(text = "View Details", onClick = onViewDetails)
                    BlackButton(
                        text = if (isSaved) "In Library" else "Add to Library",
                        onClick = onToggleLibrary,
                    )
                }
            }
        }
    }
}
