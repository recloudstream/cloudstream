package com.lagradost.cloudstream4.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPreferences
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DesktopRepositoryManager
import com.lagradost.cloudstream4.data.DirectStreamStore
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_cs_logo
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_downloads
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_extensions
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_home
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_home_outline
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_library
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_search
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_settings
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_settings_outline
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_streams
import com.lagradost.cloudstream4.providers.DesktopProviderRegistry
import com.lagradost.cloudstream4.theme.CloudStreamPrimaryColor
import com.lagradost.cloudstream4.theme.CloudStreamThemeMode
import com.lagradost.cloudstream4.viewmodels.ExtensionsViewModel2
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

sealed interface DesktopRoute {
    enum class TopLevel(
        val label: String,
        val iconSelected: DrawableResource,
        val iconUnselected: DrawableResource,
    ) : DesktopRoute {
        Home("Home", Res.drawable.ic_nav_home, Res.drawable.ic_nav_home_outline),
        Search("Search", Res.drawable.ic_nav_search, Res.drawable.ic_nav_search),
        Library("Library", Res.drawable.ic_nav_library, Res.drawable.ic_nav_library),
        Downloads("Downloads", Res.drawable.ic_nav_downloads, Res.drawable.ic_nav_downloads),
        Streams("Streams", Res.drawable.ic_nav_streams, Res.drawable.ic_nav_streams),
        Extensions("Extensions", Res.drawable.ic_nav_extensions, Res.drawable.ic_nav_extensions),
        Settings("Settings", Res.drawable.ic_nav_settings, Res.drawable.ic_nav_settings_outline),
    }

    data class Detail(
        val apiName: String,
        val url: String,
        val title: String,
        val posterUrl: String?,
    ) : DesktopRoute
}

@Composable
fun CloudStreamDesktopApp(
    settings: AppSettings,
    desktopPrefs: DesktopPreferences,
    registry: DesktopProviderRegistry,
    libraryStore: LibraryStore,
    downloadManager: DesktopDownloadManager,
    streamStore: DirectStreamStore,
    repoManager: DesktopRepositoryManager,
    extensionsViewModel: ExtensionsViewModel2,
    themeMode: CloudStreamThemeMode,
    primaryColor: CloudStreamPrimaryColor,
    onThemeModeChange: (CloudStreamThemeMode) -> Unit,
    onPrimaryColorChange: (CloudStreamPrimaryColor) -> Unit,
) {
    var activeTab by remember { mutableStateOf(DesktopRoute.TopLevel.Home) }
    val detailStack = remember { mutableStateListOf<DesktopRoute.Detail>() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var searchFocusSignal by remember { mutableStateOf(0) }
    var homeRefreshSignal by remember { mutableStateOf(0) }

    fun notify(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun openDetail(apiName: String, url: String, title: String, posterUrl: String?) {
        detailStack.add(DesktopRoute.Detail(apiName, url, title, posterUrl))
    }

    fun selectTab(tab: DesktopRoute.TopLevel) {
        activeTab = tab
        detailStack.clear()
        if (tab == DesktopRoute.TopLevel.Search) {
            searchFocusSignal++
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.isCtrlPressed && (event.key == Key.K || event.key == Key.F) -> {
                        selectTab(DesktopRoute.TopLevel.Search)
                        true
                    }
                    event.isCtrlPressed && event.key == Key.R -> {
                        homeRefreshSignal++
                        true
                    }
                    event.isCtrlPressed && event.key == Key.One -> { selectTab(DesktopRoute.TopLevel.Home); true }
                    event.isCtrlPressed && event.key == Key.Two -> { selectTab(DesktopRoute.TopLevel.Search); true }
                    event.isCtrlPressed && event.key == Key.Three -> { selectTab(DesktopRoute.TopLevel.Library); true }
                    event.isCtrlPressed && event.key == Key.Four -> { selectTab(DesktopRoute.TopLevel.Downloads); true }
                    event.isCtrlPressed && event.key == Key.Five -> { selectTab(DesktopRoute.TopLevel.Streams); true }
                    event.isCtrlPressed && event.key == Key.Six -> { selectTab(DesktopRoute.TopLevel.Extensions); true }
                    event.key == Key.Escape && detailStack.isNotEmpty() -> {
                        detailStack.removeAt(detailStack.lastIndex)
                        true
                    }
                    else -> false
                }
            },
    ) { innerPadding ->
        Row(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            // Left desktop sidebar
            SidebarNav(
                activeTab = activeTab,
                hasDetailOpen = detailStack.isNotEmpty(),
                onSelectTab = ::selectTab,
            )

            VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))

            // Main content area with subtle opacity crossfade
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                val topDetail = detailStack.lastOrNull()
                androidx.compose.animation.Crossfade(
                    targetState = topDetail?.let { "detail::${it.apiName}::${it.url}" } ?: activeTab.name,
                    animationSpec = androidx.compose.animation.core.tween(DesktopTokens.ScreenFadeMs),
                ) { _ ->
                    if (topDetail != null) {
                        DetailScreen(
                            apiName = topDetail.apiName,
                            url = topDetail.url,
                            initialTitle = topDetail.title,
                            initialPosterUrl = topDetail.posterUrl,
                            registry = registry,
                            libraryStore = libraryStore,
                            downloadManager = downloadManager,
                            desktopPrefs = desktopPrefs,
                            onBack = { detailStack.removeAt(detailStack.lastIndex) },
                            onOpenDetail = ::openDetail,
                            onNotify = ::notify,
                        )
                    } else {
                        when (activeTab) {
                            DesktopRoute.TopLevel.Home -> HomeScreen(
                                registry = registry,
                                libraryStore = libraryStore,
                                settings = settings,
                                desktopPrefs = desktopPrefs,
                                refreshSignal = homeRefreshSignal,
                                onOpenDetail = ::openDetail,
                                onNotify = ::notify,
                            )
                            DesktopRoute.TopLevel.Search -> SearchScreen(
                                registry = registry,
                                libraryStore = libraryStore,
                                settings = settings,
                                desktopPrefs = desktopPrefs,
                                focusSignal = searchFocusSignal,
                                onOpenDetail = ::openDetail,
                            )
                            DesktopRoute.TopLevel.Library -> LibraryScreen(
                                libraryStore = libraryStore,
                                desktopPrefs = desktopPrefs,
                                onOpenDetail = ::openDetail,
                                onNotify = ::notify,
                            )
                            DesktopRoute.TopLevel.Downloads -> DownloadsScreen(
                                downloadManager = downloadManager,
                                settings = settings,
                                onNotify = ::notify,
                            )
                            DesktopRoute.TopLevel.Streams -> StreamsScreen(
                                streamStore = streamStore,
                                downloadManager = downloadManager,
                                desktopPrefs = desktopPrefs,
                                onNotify = ::notify,
                            )
                            DesktopRoute.TopLevel.Extensions -> ExtensionsScreen(
                                viewModel = extensionsViewModel,
                                repoManager = repoManager,
                                onNotify = ::notify,
                            )
                            DesktopRoute.TopLevel.Settings -> SettingsScreen(
                                settings = settings,
                                desktopPrefs = desktopPrefs,
                                libraryStore = libraryStore,
                                repoManager = repoManager,
                                streamStore = streamStore,
                                currentThemeMode = themeMode,
                                currentPrimaryColor = primaryColor,
                                onThemeModeChange = onThemeModeChange,
                                onPrimaryColorChange = onPrimaryColorChange,
                                onNotify = ::notify,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarNav(
    activeTab: DesktopRoute.TopLevel,
    hasDetailOpen: Boolean,
    onSelectTab: (DesktopRoute.TopLevel) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(DesktopTokens.SidebarWidth).fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = DesktopTokens.Space3, vertical = DesktopTokens.Space4),
            verticalArrangement = Arrangement.spacedBy(DesktopTokens.Space1),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesktopTokens.Space3),
                modifier = Modifier.padding(horizontal = DesktopTokens.Space2, vertical = DesktopTokens.Space2),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(DesktopTokens.RadiusControl))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_cs_logo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column {
                    Text(
                        text = "CloudStream",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Desktop",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(DesktopTokens.Space3))

            val mainTabs = listOf(
                DesktopRoute.TopLevel.Home,
                DesktopRoute.TopLevel.Search,
                DesktopRoute.TopLevel.Library,
                DesktopRoute.TopLevel.Downloads,
                DesktopRoute.TopLevel.Streams,
                DesktopRoute.TopLevel.Extensions,
            )

            mainTabs.forEachIndexed { index, tab ->
                SidebarItem(
                    tab = tab,
                    selected = !hasDetailOpen && activeTab == tab,
                    shortcutHint = "Ctrl+${index + 1}",
                    onClick = { onSelectTab(tab) },
                )
            }

            Spacer(Modifier.weight(1f))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(vertical = DesktopTokens.Space2),
            )

            SidebarItem(
                tab = DesktopRoute.TopLevel.Settings,
                selected = !hasDetailOpen && activeTab == DesktopRoute.TopLevel.Settings,
                shortcutHint = null,
                onClick = { onSelectTab(DesktopRoute.TopLevel.Settings) },
            )
        }
    }
}

@Composable
private fun SidebarItem(
    tab: DesktopRoute.TopLevel,
    selected: Boolean,
    shortcutHint: String?,
    onClick: () -> Unit,
) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isHovered = interactionSource.collectIsHoveredAsState().value
    val bgColor by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            isHovered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            else -> androidx.compose.ui.graphics.Color.Transparent
        },
        animationSpec = androidx.compose.animation.core.tween(DesktopTokens.HoverTransitionMs),
    )
    val contentColor by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primary
            isHovered -> MaterialTheme.colorScheme.onBackground
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = androidx.compose.animation.core.tween(DesktopTokens.HoverTransitionMs),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DesktopTokens.RadiusControl))
            .background(bgColor)
            .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
            .hoverable(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = DesktopTokens.Space3, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesktopTokens.Space3),
    ) {
        Icon(
            painter = painterResource(if (selected) tab.iconSelected else tab.iconUnselected),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = tab.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (shortcutHint != null && isHovered) {
            Text(
                text = shortcutHint,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = DesktopTokens.TabularNumerals,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
