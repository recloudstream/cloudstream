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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.BlackTextField
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.WhiteFilterChip
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DesktopRepositoryManager
import com.lagradost.cloudstream4.data.PluginCompatibility
import com.lagradost.cloudstream4.desktop.generated.resources.Res
import com.lagradost.cloudstream4.desktop.generated.resources.ic_delete
import com.lagradost.cloudstream4.desktop.generated.resources.ic_nav_extensions
import com.lagradost.cloudstream4.desktop.generated.resources.ic_refresh
import com.lagradost.cloudstream4.viewmodels.AddRepositoryDialog
import com.lagradost.cloudstream4.viewmodels.ExtensionsAction
import com.lagradost.cloudstream4.viewmodels.ExtensionsEffect
import com.lagradost.cloudstream4.viewmodels.ExtensionsViewModel2
import com.lagradost.cloudstream4.viewmodels.Plugin
import com.lagradost.cloudstream4.viewmodels.PluginStatus
import com.lagradost.cloudstream4.viewmodels.RepositoryStatus
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
fun ExtensionsScreen(
    viewModel: ExtensionsViewModel2,
    repoManager: DesktopRepositoryManager,
    onNotify: (String) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val archiveInfos by repoManager.archiveInfos.collectAsState()
    val loadedPaths by repoManager.loadedPluginPaths.collectAsState()
    val loadedProviderNames by repoManager.loadedProviderNames.collectAsState()
    val loadErrors by repoManager.pluginLoadErrors.collectAsState()
    val scope = rememberCoroutineScope()
    var searchText by remember { mutableStateOf("") }

    LaunchedEffect(viewModel) {
        viewModel.onAction(ExtensionsAction.Init)
    }
    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is ExtensionsEffect.RepositoryAdded -> {
                    onNotify("Added repository: ${effect.repository.name}")
                }
            }
        }
    }

    val repoList = remember(state.repositories) {
        state.repositories.sorted.mapNotNull { state.repositories[it] }
    }
    val pluginList = remember(state.plugins) {
        state.plugins.sorted.mapNotNull { state.plugins[it] }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PageHeader(
            title = "Extensions",
            subtitle = "${repoList.size} repos  ${state.plugins.state.downloadedAndEnabled + state.plugins.state.downloadedAndDisabled} installed  ${loadedPaths.size} active",
            actions = {
                ExtensionsHeaderActions(
                    installedCount = state.plugins.state.downloadedAndEnabled + state.plugins.state.downloadedAndDisabled,
                    showAddRepo = repoList.isNotEmpty() || pluginList.isNotEmpty(),
                    onImport = {
                        val file = DesktopPaths.pickFile(
                            title = "Import CloudStream Plugin",
                            extensions = listOf("jar", "cs3"),
                            description = "CloudStream Plugins",
                        ) ?: return@ExtensionsHeaderActions
                        scope.launch {
                            repoManager.importLocalPlugin(file)
                                .onSuccess { info ->
                                    onNotify(formatImportMessage(file.name, info.compatibility))
                                    viewModel.onAction(ExtensionsAction.Init)
                                }
                                .onFailure { t -> onNotify("Import failed: ${t.message}") }
                        }
                    },
                    onUpdateAll = { viewModel.onAction(ExtensionsAction.UpdateAllPlugins) },
                    onAddRepo = { viewModel.onAction(ExtensionsAction.SetRepositoryDialog(AddRepositoryDialog())) },
                )
            },
        )

        // Compatibility notice banner
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        ) {
            Text(
                text = "Install plugins from a repository below to add them to Home and Search. Android .cs3 extensions are automatically translated to JVM bytecode using dex2jar; plugins requiring WebView or native Android libraries may not load.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }

        Spacer(Modifier.height(12.dp))

        // Search bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BlackTextField(
                value = searchText,
                placeHolder = "Search plugins...",
                singleLine = true,
                modifier = Modifier.weight(1f),
                onValueChange = {
                    searchText = it
                    viewModel.onAction(ExtensionsAction.Search(it))
                },
            )
            if (state.pluginFilter.repository != null) {
                BlackButton(
                    text = "All Repositories",
                    onClick = { viewModel.onAction(ExtensionsAction.ClearPluginSearch) },
                )
            }
            SmallIconActionButton(
                icon = Res.drawable.ic_refresh,
                contentDescription = "Refresh repositories",
                onClick = { viewModel.onAction(ExtensionsAction.Init) },
            )
        }

        Spacer(Modifier.height(10.dp))

        // Repository selector chips
        if (repoList.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    WhiteFilterChip(
                        selected = state.pluginFilter.repository == null,
                        label = "All Repos",
                        onClick = { viewModel.onAction(ExtensionsAction.SelectRepository(null)) },
                    )
                }
                items(repoList, key = { it.uuid.toString() }) { repo ->
                    WhiteFilterChip(
                        selected = state.pluginFilter.repository == repo.uuid,
                        label = repo.info.name,
                        onClick = {
                            val target = if (state.pluginFilter.repository == repo.uuid) null else repo.uuid
                            viewModel.onAction(ExtensionsAction.SelectRepository(target))
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (repoList.isEmpty() && pluginList.isEmpty()) {
                item(key = "empty") {
                    EmptyStateView(
                        icon = Res.drawable.ic_nav_extensions,
                        title = "No repositories added yet",
                        description = "Add a CloudStream repository URL (https://.../repo.json or cloudstreamrepo://) or import a local JVM plugin.",
                        actionLabel = "Add Repository",
                        onAction = { viewModel.onAction(ExtensionsAction.SetRepositoryDialog(AddRepositoryDialog())) },
                    )
                }
            }

            if (repoList.isNotEmpty() && !state.searchPlugins) {
                item(key = "repos-title") {
                    Text(
                        text = "Repositories",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(repoList, key = { "repo_${it.uuid}" }) { repo ->
                    RepositoryCard(
                        repo = repo,
                        onSelect = { viewModel.onAction(ExtensionsAction.SelectRepository(repo.uuid)) },
                        onReload = { viewModel.onAction(ExtensionsAction.ReloadRepository(repo.uuid)) },
                        onDelete = { viewModel.onAction(ExtensionsAction.DeleteRepository(repo.uuid)) },
                    )
                }
            }

            if (pluginList.isNotEmpty()) {
                item(key = "plugins-title") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Plugins (${pluginList.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(pluginList, key = { "plugin_${it.uuid}" }) { plugin ->
                    val archiveInfo = plugin.downloadLocation?.let { archiveInfos[it] }
                    val isLoaded = plugin.downloadLocation != null && loadedPaths.contains(plugin.downloadLocation)
                    val providerNames = plugin.downloadLocation?.let { loadedProviderNames[it] }.orEmpty()
                    val loadError = plugin.downloadLocation?.let { loadErrors[it] }
                    PluginRow(
                        plugin = plugin,
                        compat = archiveInfo?.compatibility,
                        isLoaded = isLoaded,
                        providerNames = providerNames,
                        loadError = loadError,
                        onDownload = { viewModel.onAction(ExtensionsAction.DownloadPlugin(plugin.uuid)) },
                        onLoad = {
                            val path = plugin.downloadLocation ?: return@PluginRow
                            scope.launch {
                                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    repoManager.loadJvmPlugin(java.io.File(path))
                                }
                                res.onSuccess {
                                    onNotify("Loaded ${plugin.info.name} into Home and Search")
                                }.onFailure { err ->
                                    onNotify("Could not load ${plugin.info.name}: ${err.message}")
                                }
                            }
                        },
                        onDelete = { viewModel.onAction(ExtensionsAction.DeletePlugin(plugin.uuid)) },
                    )
                }
            }
        }
    }

    state.addDialog?.let { dialog ->
        var urlInput by remember(dialog.url) { mutableStateOf(dialog.url) }
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = {
                if (!dialog.loading) viewModel.onAction(ExtensionsAction.SetRepositoryDialog(null))
            },
            title = { Text("Add Extension Repository") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter a repository manifest URL (repo.json), cloudstreamrepo:// link, or shortcode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BlackTextField(
                        value = urlInput,
                        placeHolder = "https://raw.githubusercontent.com/.../repo.json",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        onValueChange = { urlInput = it },
                    )
                    if (dialog.loading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    dialog.error?.let { err ->
                        Text(
                            text = err.message ?: "Failed to add repository",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                WhiteButton(
                    text = if (dialog.loading) "Adding..." else "Add",
                    onClick = {
                        if (!dialog.loading && urlInput.isNotBlank()) {
                            viewModel.onAction(ExtensionsAction.DownloadRepositoryWithDialog(urlInput))
                        }
                    },
                )
            },
            dismissButton = {
                BlackButton(
                    text = "Cancel",
                    onClick = { viewModel.onAction(ExtensionsAction.SetRepositoryDialog(null)) },
                )
            },
        )
    }

    state.updateAllPluginsDialog?.let { updating ->
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { viewModel.onAction(ExtensionsAction.CancelPluginsUpdate) },
            title = { Text("Updating Plugins") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val progress = if (updating.total > 0) updating.progress.toFloat() / updating.total else 1f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Updated ${updating.downloaded} / ${updating.total}  (failed: ${updating.failed})")
                }
            },
            confirmButton = {
                WhiteButton(
                    text = if (updating.progress >= updating.total) "Done" else "Cancel",
                    onClick = { viewModel.onAction(ExtensionsAction.CancelPluginsUpdate) },
                )
            },
        )
    }
}

@Composable
private fun PluginRow(
    plugin: Plugin,
    compat: PluginCompatibility?,
    isLoaded: Boolean,
    providerNames: List<String>,
    loadError: String?,
    onDownload: () -> Unit,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!plugin.info.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = plugin.info.iconUrl,
                            contentDescription = plugin.info.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            painter = painterResource(Res.drawable.ic_nav_extensions),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = plugin.info.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        StatusPill("v${plugin.info.version}")
                        plugin.info.language?.takeIf { it.isNotBlank() }?.let { StatusPill(it.uppercase()) }
                        PluginStatusBadge(compat = compat, isLoaded = isLoaded, loadError = loadError)
                    }
                    PluginRowDetails(plugin = plugin, isLoaded = isLoaded, providerNames = providerNames, loadError = loadError)
                }
                PluginRowStatusText(status = plugin.status)
                PluginRowActions(
                    hasDownload = plugin.downloadLocation != null,
                    hasSource = plugin.source != null,
                    isLoaded = isLoaded,
                    hasError = loadError != null,
                    onDownload = onDownload,
                    onLoad = onLoad,
                    onDelete = onDelete,
                )
            }
            PluginDownloadBar(status = plugin.status)
        }
    }
}

@Composable
private fun PluginStatusBadge(compat: PluginCompatibility?, isLoaded: Boolean, loadError: String?) {
    when {
        isLoaded -> StatusPill(
            "Active",
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
            contentColor = MaterialTheme.colorScheme.primary,
        )
        loadError != null -> StatusPill(
            "Load Error",
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
            contentColor = MaterialTheme.colorScheme.error,
        )
        compat == PluginCompatibility.AndroidDexOnly -> StatusPill(
            "DEX",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        compat == PluginCompatibility.JvmCompatible -> StatusPill(
            "JVM Ready",
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun PluginRowDetails(
    plugin: Plugin,
    isLoaded: Boolean,
    providerNames: List<String>,
    loadError: String?,
) {
    val desc = plugin.info.description?.takeIf { it.isNotBlank() }
        ?: plugin.info.authors.takeIf { it.isNotEmpty() }?.joinToString(", ") { "by $it" }
        ?: plugin.info.internalName
    Text(
        text = desc,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (isLoaded && providerNames.isNotEmpty()) {
        Text(
            text = "Active providers: ${providerNames.joinToString(", ")}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    } else if (!isLoaded && !loadError.isNullOrBlank()) {
        Text(
            text = loadError,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PluginRowStatusText(status: PluginStatus) {
    when (status) {
        is PluginStatus.Downloading -> {
            val total = status.total
            Text(
                text = if (total != null && total > 0) "${status.progress * 100 / total}%"
                else DesktopDownloadManager.formatBytes(status.progress),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        is PluginStatus.Failed -> Text(
            text = status.cause.message ?: "Error",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 1,
        )
        PluginStatus.Idle -> Unit
    }
}

@Composable
private fun PluginRowActions(
    hasDownload: Boolean,
    hasSource: Boolean,
    isLoaded: Boolean,
    hasError: Boolean,
    onDownload: () -> Unit,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
) {
    when {
        hasDownload -> {
            if (!isLoaded) {
                BlackButton(text = if (hasError) "Retry Load" else "Load", onClick = onLoad)
            }
            SmallIconActionButton(
                icon = Res.drawable.ic_delete,
                contentDescription = "Uninstall plugin",
                onClick = onDelete,
            )
        }
        hasSource -> WhiteButton(text = "Install", onClick = onDownload)
    }
}

@Composable
private fun PluginDownloadBar(status: PluginStatus) {
    val dl = status as? PluginStatus.Downloading ?: return
    val total = dl.total
    if (total != null && total > 0) {
        LinearProgressIndicator(
            progress = { (dl.progress.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(4.dp),
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
    }
}

private fun formatImportMessage(fileName: String, compat: PluginCompatibility): String = when (compat) {
    PluginCompatibility.JvmCompatible -> "Imported and loaded JVM plugin: $fileName"
    PluginCompatibility.AndroidDexOnly -> "Translated and loaded $fileName"
    PluginCompatibility.InvalidArchive -> "Imported $fileName, but archive appears invalid"
}

@Composable
private fun ExtensionsHeaderActions(
    installedCount: Int,
    showAddRepo: Boolean,
    onImport: () -> Unit,
    onUpdateAll: () -> Unit,
    onAddRepo: () -> Unit,
) {
    BlackButton(
        text = "Open Folder",
        onClick = { DesktopPaths.revealInFileManager(DesktopPaths.pluginsDir) },
    )
    BlackButton(text = "Import .jar/.cs3", onClick = onImport)
    if (installedCount > 0) {
        BlackButton(text = "Update All", onClick = onUpdateAll)
    }
    if (showAddRepo) {
        WhiteButton(text = "Add Repository", onClick = onAddRepo)
    }
}

@Composable
private fun RepositoryCard(
    repo: com.lagradost.cloudstream4.viewmodels.Repository,
    onSelect: () -> Unit,
    onReload: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!repo.info.iconUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = repo.info.iconUrl,
                        contentDescription = repo.info.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_nav_extensions),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = repo.info.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    RepositoryStatusBadge(status = repo.status)
                }
                Text(
                    text = repo.info.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                (repo.status as? RepositoryStatus.Failure)?.let { fail ->
                    Text(
                        text = fail.cause.message ?: "Failed to load",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SmallIconActionButton(
                icon = Res.drawable.ic_refresh,
                contentDescription = "Reload repository",
                onClick = onReload,
            )
            SmallIconActionButton(
                icon = Res.drawable.ic_delete,
                contentDescription = "Delete repository",
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun RepositoryStatusBadge(status: RepositoryStatus) {
    when (status) {
        RepositoryStatus.Loading -> CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
        )
        RepositoryStatus.Success -> StatusPill(
            "Loaded",
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            contentColor = MaterialTheme.colorScheme.primary,
        )
        is RepositoryStatus.Failure -> StatusPill(
            "Error",
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.18f),
            contentColor = MaterialTheme.colorScheme.error,
        )
    }
}
