package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.WhiteFilterChip
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.data.WatchHistoryEntry
import com.lagradost.cloudstream4.data.WatchStatus
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_bookmark
import com.lagradost.cloudstream4.desktop.generated.resources.ic_bookmark_border
import com.lagradost.cloudstream4.desktop.generated.resources.ic_chevron_down
import com.lagradost.cloudstream4.desktop.generated.resources.ic_chevron_left
import com.lagradost.cloudstream4.desktop.generated.resources.ic_copy
import com.lagradost.cloudstream4.desktop.generated.resources.ic_movie
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_downloads
import com.lagradost.cloudstream4.desktop.generated.resources.ic_open_in_new
import com.lagradost.cloudstream4.desktop.generated.resources.ic_play
import com.lagradost.cloudstream4.generated.resources.Res as SharedRes
import com.lagradost.cloudstream4.generated.resources.arrow_back
import com.lagradost.cloudstream4.player.ExternalPlayerLauncher
import com.lagradost.cloudstream4.player.PlaybackRequest
import com.lagradost.cloudstream4.providers.DesktopProviderRegistry
import com.lagradost.cloudstream4.setPlainText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    apiName: String,
    url: String,
    initialTitle: String,
    initialPosterUrl: String?,
    registry: DesktopProviderRegistry,
    libraryStore: LibraryStore,
    downloadManager: DesktopDownloadManager,
    desktopPrefs: DesktopPreferences,
    onBack: () -> Unit,
    onOpenDetail: (apiName: String, url: String, title: String, posterUrl: String?) -> Unit,
    onNotify: (String) -> Unit,
) {
    val provider = remember(apiName) { registry.findByName(apiName) ?: registry.builtInTmdb }
    val librarySnapshot by libraryStore.snapshot.collectAsState()
    val itemId = remember(apiName, url) { libraryStore.itemId(apiName, url) }
    val savedItem = remember(librarySnapshot, itemId) { librarySnapshot.items.firstOrNull { it.id == itemId } }

    var isLoading by remember(url) { mutableStateOf(true) }
    var errorMessage by remember(url) { mutableStateOf<String?>(null) }
    var loadResponse by remember(url) { mutableStateOf<LoadResponse?>(null) }
    var selectedSeason by remember(url) { mutableStateOf<Int?>(null) }
    var statusMenuOpen by remember { mutableStateOf(false) }

    var activeExtractData by remember { mutableStateOf<Pair<String, String?>?>(null) } // (label, data)
    var showDirectPlayDialog by remember { mutableStateOf(false) }
    var directPlayTitle by remember { mutableStateOf(initialTitle) }

    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(apiName, url) {
        isLoading = true
        errorMessage = null
        val result = withContext(Dispatchers.IO) {
            runCatching { provider.load(url) }
        }
        isLoading = false
        result.onSuccess { res ->
            if (res == null) {
                errorMessage = "No details returned by ${provider.name}."
            } else {
                loadResponse = res
                val firstSeason = when (res) {
                    is TvSeriesLoadResponse -> res.episodes.mapNotNull { it.season }.distinct().sorted().firstOrNull()
                    else -> null
                }
                selectedSeason = firstSeason
            }
        }.onFailure { t ->
            errorMessage = t.message ?: "Failed to load details"
        }
    }

    val episodes: List<Episode> = remember(loadResponse) {
        when (val res = loadResponse) {
            is TvSeriesLoadResponse -> res.episodes
            is AnimeLoadResponse -> res.episodes[DubStatus.Subbed]
                ?: res.episodes[DubStatus.Dubbed]
                ?: res.episodes.values.firstOrNull()
                ?: emptyList()
            else -> emptyList()
        }
    }
    val seasons = remember(episodes) {
        episodes.mapNotNull { it.season }.distinct().sorted()
    }
    val visibleEpisodes = remember(episodes, selectedSeason) {
        if (selectedSeason == null || seasons.isEmpty()) episodes
        else episodes.filter { it.season == selectedSeason }
    }

    fun episodeKey(ep: Episode): String = "S${ep.season ?: 0}E${ep.episode ?: 0}"

    fun recordPlayHistory(ep: Episode?, streamUrl: String?) {
        val res = loadResponse
        libraryStore.recordHistory(
            WatchHistoryEntry(
                itemId = itemId,
                title = res?.name ?: initialTitle,
                url = url,
                apiName = apiName,
                type = res?.type?.name ?: "Movie",
                posterUrl = res?.posterUrl ?: initialPosterUrl,
                episodeKey = ep?.let(::episodeKey),
                episodeLabel = ep?.let { "S${it.season ?: 1}E${it.episode ?: 1} ${it.name.orEmpty()}".trim() },
                streamUrl = streamUrl,
            )
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top back bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SmallIconActionButton(
                icon = Res.drawable.ic_chevron_left,
                contentDescription = "Back",
                onClick = onBack,
            )
            Text(
                text = loadResponse?.name ?: initialTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BlackButton(
                text = "Open in Browser",
                onClick = { DesktopPaths.openUrl(url) },
            )
        }

        when {
            isLoading -> LoadingView("Loading details from ${provider.name}...", modifier = Modifier.weight(1f))
            errorMessage != null -> ErrorStateView(
                message = errorMessage!!,
                onRetry = null,
                modifier = Modifier.weight(1f),
            )
            loadResponse != null -> {
                val res = loadResponse!!
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    item(key = "header") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(190.dp)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    val poster = res.posterUrl ?: initialPosterUrl
                                    if (!poster.isNullOrBlank()) {
                                        AsyncImage(
                                            model = poster,
                                            contentDescription = res.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(Res.drawable.ic_movie),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(44.dp).align(Alignment.Center),
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = res.name,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        StatusPill(res.apiName)
                                        formatTvTypeBadge(res.type)?.let { StatusPill(it) }
                                        res.year?.let { StatusPill(it.toString()) }
                                        res.duration?.takeIf { it > 0 }?.let { StatusPill("${it}m") }
                                        res.contentRating?.takeIf { it.isNotBlank() }?.let { StatusPill(it) }
                                        res.score?.toDouble(10)?.takeIf { it > 0.0 }?.let {
                                            Surface(
                                                shape = RoundedCornerShape(DesktopTokens.RadiusSmall),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                            ) {
                                                RatingLabel(
                                                    scoreText = "%.1f / 10".format(it),
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                        }
                                    }

                                    if (!res.tags.isNullOrEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            res.tags!!.forEach { tag ->
                                                StatusPill(
                                                    text = tag,
                                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                    contentColor = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }

                                    if (!res.plot.isNullOrBlank()) {
                                        Text(
                                            text = res.plot!!,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    Spacer(Modifier.height(4.dp))

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (res is MovieLoadResponse) {
                                            WhiteButton(
                                                text = "Play / Links",
                                                onClick = {
                                                    if (provider === registry.builtInTmdb) {
                                                        directPlayTitle = res.name
                                                        showDirectPlayDialog = true
                                                    } else {
                                                        activeExtractData = res.name to res.dataUrl
                                                    }
                                                },
                                            )
                                        } else {
                                            WhiteButton(
                                                text = "Play Stream URL",
                                                onClick = {
                                                    directPlayTitle = res.name
                                                    showDirectPlayDialog = true
                                                },
                                            )
                                        }

                                        Box {
                                            BlackButton(
                                                text = savedItem?.status?.label ?: "Add to Library",
                                                onClick = { statusMenuOpen = true },
                                            )
                                            DropdownMenu(
                                                expanded = statusMenuOpen,
                                                onDismissRequest = { statusMenuOpen = false },
                                                containerColor = MaterialTheme.colorScheme.surface,
                                            ) {
                                                WatchStatus.entries.forEach { st ->
                                                    DropdownMenuItem(
                                                        text = { Text(st.label) },
                                                        onClick = {
                                                            libraryStore.setWatchStatus(
                                                                apiName = apiName,
                                                                url = url,
                                                                title = res.name,
                                                                type = res.type.name,
                                                                posterUrl = res.posterUrl,
                                                                year = res.year,
                                                                score = res.score?.toDouble(10),
                                                                status = st,
                                                                totalEpisodes = episodes.size.takeIf { it > 0 },
                                                            )
                                                            statusMenuOpen = false
                                                            onNotify("Saved as ${st.label}")
                                                        },
                                                    )
                                                }
                                                if (savedItem != null) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                "Remove from Library",
                                                                color = MaterialTheme.colorScheme.error,
                                                            )
                                                        },
                                                        onClick = {
                                                            libraryStore.removeItem(itemId)
                                                            statusMenuOpen = false
                                                            onNotify("Removed from Library")
                                                        },
                                                    )
                                                }
                                            }
                                        }

                                        SmallIconActionButton(
                                            icon = if (savedItem?.isFavorite == true) Res.drawable.ic_bookmark else Res.drawable.ic_bookmark_border,
                                            contentDescription = "Toggle favorite",
                                            onClick = {
                                                libraryStore.toggleFavorite(
                                                    apiName = apiName,
                                                    url = url,
                                                    title = res.name,
                                                    type = res.type.name,
                                                    posterUrl = res.posterUrl,
                                                    year = res.year,
                                                    score = res.score?.toDouble(10),
                                                )
                                                onNotify(if (savedItem?.isFavorite == true) "Removed favorite" else "Added to favorites")
                                            },
                                        )

                                        res.trailers.firstOrNull()?.let { trailer ->
                                            BlackButton(
                                                text = "Watch Trailer",
                                                onClick = {
                                                    DesktopPaths.openUrl(trailer.extractorUrl)
                                                    onNotify("Opening trailer in browser")
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (episodes.isNotEmpty()) {
                        item(key = "episodes-header") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Episodes (${episodes.size})",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                if (seasons.size > 1) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(seasons) { seasonNum ->
                                            WhiteFilterChip(
                                                selected = selectedSeason == seasonNum,
                                                label = "Season $seasonNum",
                                                onClick = { selectedSeason = seasonNum },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        items(visibleEpisodes, key = { "${it.season ?: 0}_${it.episode ?: 0}_${it.data.hashCode()}" }) { ep ->
                            val epKey = episodeKey(ep)
                            val isWatched = savedItem?.watchedEpisodes?.contains(epKey) == true
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Checkbox(
                                        checked = isWatched,
                                        onCheckedChange = {
                                            libraryStore.toggleEpisodeWatched(
                                                apiName = apiName,
                                                url = url,
                                                title = res.name,
                                                type = res.type.name,
                                                posterUrl = res.posterUrl,
                                                episodeKey = epKey,
                                                totalEpisodes = episodes.size,
                                            )
                                        },
                                    )
                                    if (!ep.posterUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ep.posterUrl,
                                            contentDescription = ep.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .width(116.dp)
                                                .height(66.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = buildString {
                                                append("Episode ${ep.episode ?: "?"}")
                                                if (!ep.name.isNullOrBlank()) append(": ${ep.name}")
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!ep.description.isNullOrBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = ep.description!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    WhiteButton(
                                        text = "Play",
                                        onClick = {
                                            val epLabel = "${res.name} - $epKey"
                                            if (provider === registry.builtInTmdb) {
                                                directPlayTitle = epLabel
                                                recordPlayHistory(ep, null)
                                                showDirectPlayDialog = true
                                            } else {
                                                recordPlayHistory(ep, null)
                                                activeExtractData = epLabel to ep.data
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (!res.actors.isNullOrEmpty()) {
                        item(key = "cast") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Cast",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(res.actors!!.take(20), key = { "${it.actor.name}_${it.roleString}" }) { actorData ->
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.width(100.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(76.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                            ) {
                                                if (!actorData.actor.image.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = actorData.actor.image,
                                                        contentDescription = actorData.actor.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = actorData.actor.name,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onBackground,
                                            )
                                            actorData.roleString?.takeIf { it.isNotBlank() }?.let { role ->
                                                Text(
                                                    text = role,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!res.recommendations.isNullOrEmpty()) {
                        item(key = "recommendations") {
                            SectionCarousel(
                                title = "Recommendations",
                                items = res.recommendations!!,
                                posterWidth = 152.dp,
                                showTitle = true,
                                showRating = true,
                                onItemClick = { item ->
                                    onOpenDetail(item.apiName, item.url, item.name, item.posterUrl)
                                },
                            )
                        }
                    }

                    item(key = "bottom-spacer") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (showDirectPlayDialog) {
        PlayStreamDialog(
            initialTitle = directPlayTitle,
            onDismiss = { showDirectPlayDialog = false },
            onPlay = { request ->
                recordPlayHistory(null, request.url)
                ExternalPlayerLauncher.launch(request, desktopPrefs)
                    .onSuccess { onNotify(it) }
                    .onFailure { onNotify("Playback error: ${it.message}") }
            },
            onDownload = { title, streamUrl, headers ->
                downloadManager.enqueue(title = title, url = streamUrl, headers = headers)
                onNotify("Added \"$title\" to Downloads")
            },
        )
    }

    activeExtractData?.let { (label, data) ->
        ExtractLinksDialog(
            title = label,
            provider = provider,
            data = data.orEmpty(),
            onDismiss = { activeExtractData = null },
            onPlay = { req ->
                recordPlayHistory(null, req.url)
                ExternalPlayerLauncher.launch(req, desktopPrefs)
                    .onSuccess { onNotify(it) }
                    .onFailure { onNotify("Playback error: ${it.message}") }
            },
            onDownload = { title, streamUrl, headers ->
                downloadManager.enqueue(title = title, url = streamUrl, headers = headers)
                onNotify("Added \"$title\" to Downloads")
            },
            onCopy = { text, msg ->
                scope.launch {
                    clipboard.setPlainText("CloudStream", text)
                    onNotify(msg)
                }
            },
        )
    }
}

@Composable
private fun ExtractLinksDialog(
    title: String,
    provider: com.lagradost.cloudstream3.MainAPI,
    data: String,
    onDismiss: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onDownload: (title: String, url: String, headers: Map<String, String>) -> Unit,
    onCopy: (text: String, message: String) -> Unit,
) {
    val links = remember { mutableStateListOf<ExtractorLink>() }
    val subtitles = remember { mutableStateListOf<SubtitleFile>() }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(provider, data) {
        loading = true
        error = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                provider.loadLinks(
                    data = data,
                    isCasting = false,
                    subtitleCallback = { sub -> subtitles += sub },
                    callback = { link -> links += link },
                )
            }
        }
        loading = false
        res.onFailure { t -> error = t.message ?: "Failed to extract links" }
    }

    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surface,
        onDismissRequest = onDismiss,
        title = { Text("Sources for $title", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Extracting streams...")
                    }
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                }
                if (!loading && links.isEmpty() && error == null) {
                    Text(
                        "No stream links were returned by ${provider.name}.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                links.forEach { link ->
                    val req = PlaybackRequest(
                        url = link.url,
                        title = title,
                        referer = link.referer.takeIf { it.isNotBlank() },
                        headers = link.headers,
                        subtitleUrl = subtitles.firstOrNull()?.url,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${link.source}: ${link.name}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${link.quality}p  ${link.type.name}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = DesktopTokens.TabularNumerals,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            SmallIconActionButton(
                                icon = Res.drawable.ic_copy,
                                contentDescription = "Copy mpv command",
                                onClick = {
                                    onCopy(
                                        ExternalPlayerLauncher.buildMpvCommandString(req),
                                        "Copied mpv command"
                                    )
                                },
                            )
                            SmallIconActionButton(
                                icon = Res.drawable.ic_nav_downloads,
                                contentDescription = "Download",
                                onClick = { onDownload(title, link.url, link.headers) },
                            )
                            WhiteButton(
                                text = "Play",
                                onClick = { onPlay(req) },
                            )
                        }
                    }
                }
                if (subtitles.isNotEmpty()) {
                    Text(
                        text = "${subtitles.size} subtitle track(s) found",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            BlackButton(text = "Close", onClick = onDismiss)
        },
    )
}
