package com.lagradost.cloudstream4.data

import android.content.Context
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin as CloudStreamPlugin
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.viewmodels.DigestPair
import com.lagradost.cloudstream4.viewmodels.Plugin
import com.lagradost.cloudstream4.viewmodels.PluginDownloadSource
import com.lagradost.cloudstream4.viewmodels.PluginInfo
import com.lagradost.cloudstream4.viewmodels.PluginStatus
import com.lagradost.cloudstream4.viewmodels.RepositoryInfo
import com.lagradost.cloudstream4.viewmodels.RepositoryManager
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.URLClassLoader
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

class DesktopRepositoryManager(
    private val settings: AppSettings,
    private val reposFile: File = DesktopPaths.repositoriesFile,
    private val pluginsDir: File = DesktopPaths.pluginsDir,
    private val onProvidersChanged: () -> Unit = {},
) : RepositoryManager {

    private val repoLock = Mutex()
    private val loadedPlugins = ConcurrentHashMap<String, Pair<BasePlugin, URLClassLoader>>()
    private val archiveInfoCache = ConcurrentHashMap<String, PluginArchiveInfo>()
    private val loadErrors = ConcurrentHashMap<String, String>()
    private val providerNamesByPlugin = ConcurrentHashMap<String, List<String>>()

    private val _archiveInfos = MutableStateFlow<Map<String, PluginArchiveInfo>>(emptyMap())
    val archiveInfos: StateFlow<Map<String, PluginArchiveInfo>> = _archiveInfos.asStateFlow()

    private val _loadedPluginPaths = MutableStateFlow<Set<String>>(emptySet())
    val loadedPluginPaths: StateFlow<Set<String>> = _loadedPluginPaths.asStateFlow()

    private val _loadedProviderNames = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val loadedProviderNames: StateFlow<Map<String, List<String>>> = _loadedProviderNames.asStateFlow()

    private val _pluginLoadErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val pluginLoadErrors: StateFlow<Map<String, String>> = _pluginLoadErrors.asStateFlow()

    private val _savedRepositories = MutableStateFlow(loadSavedRepos())
    val savedRepositories: StateFlow<List<SavedRepository>> = _savedRepositories.asStateFlow()

    private fun loadSavedRepos(): List<SavedRepository> {
        pluginsDir.mkdirs()
        return DesktopStorage.readJson(reposFile, emptyList())
    }

    private fun persistRepos(list: List<SavedRepository>) {
        _savedRepositories.value = list
        runCatching { DesktopStorage.writeJsonAtomic(reposFile, list) }
    }

    fun getArchiveInfo(location: String?): PluginArchiveInfo? {
        if (location == null) return null
        return archiveInfoCache.getOrPut(location) {
            val info = PluginArchiveInspector.inspect(File(location))
            _archiveInfos.value = archiveInfoCache.toMap()
            info
        }
    }

    fun replaceRepositories(repos: List<SavedRepository>) {
        persistRepos(repos)
    }

    override fun getRepositories(): List<RepositoryInfo> =
        _savedRepositories.value.map {
            RepositoryInfo(
                iconUrl = it.iconUrl,
                name = it.name,
                url = it.url,
                description = it.description,
            )
        }

    override suspend fun getPlugins(
        repository: RepositoryInfo,
        repositoryUuid: Uuid,
    ): Pair<RepositoryInfo, List<Plugin>> = withContext(Dispatchers.IO) {
        if (repository.name == "Local plugins" && repository.url == "https://github.com/recloudstream/cloudstream") {
            return@withContext repository to getLocalPlugins(repositoryUuid)
        }
        val useProxy = settings.general.jsdelivrProxy.get()
        val resolvedUrl = RepositoryUrlParser.resolveRepoUrl(repository.url)
            ?: throw IllegalArgumentException("Invalid repository URL or shortcode: ${repository.url}")

        val manifestResponse = app.get(RepositoryUrlParser.convertRawGitUrl(resolvedUrl, useProxy))
        if (!manifestResponse.okhttpResponse.isSuccessful) {
            throw IllegalStateException("HTTP ${manifestResponse.code} fetching repository manifest")
        }
        val manifest = DesktopStorage.decodeJson<RepoManifestJson>(manifestResponse.text)

        val updatedInfo = RepositoryInfo(
            iconUrl = manifest.iconUrl?.let { resolveRelativeUrl(resolvedUrl, it) } ?: repository.iconUrl,
            name = manifest.name?.takeIf { it.isNotBlank() } ?: repository.name,
            url = resolvedUrl,
            description = manifest.description ?: repository.description,
        )

        val pluginListUrls = manifest.pluginLists.orEmpty()
            .filter { it.isNotBlank() }
            .map { resolveRelativeUrl(resolvedUrl, it) }
        require(pluginListUrls.isNotEmpty()) { "Repository manifest contains no pluginLists URLs" }

        val fetchedPlugins = fetchPluginLists(pluginListUrls, useProxy)
        val plugins = fetchedPlugins.mapNotNull { toPluginModel(it, resolvedUrl, repositoryUuid) }
        updatedInfo to plugins
    }

    private suspend fun fetchPluginLists(pluginListUrls: List<String>, useProxy: Boolean): List<SitePluginJson> {
        val fetchedResults = coroutineScope {
            pluginListUrls.map { listUrl ->
                async(Dispatchers.IO) {
                    runCatching {
                        val resp = app.get(RepositoryUrlParser.convertRawGitUrl(listUrl, useProxy))
                        if (!resp.okhttpResponse.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code} fetching $listUrl")
                        }
                        DesktopStorage.decodeJson<List<SitePluginJson>>(resp.text)
                    }
                }
            }.awaitAll()
        }
        val fetchedPlugins = mutableListOf<SitePluginJson>()
        val listErrors = mutableListOf<String>()
        fetchedResults.forEachIndexed { idx, res ->
            res.onSuccess { fetchedPlugins += it }
                .onFailure { err ->
                    val msg = "${pluginListUrls[idx]}: ${err.message ?: err::class.simpleName}"
                    listErrors += msg
                    System.err.println("[DesktopRepositoryManager] Failed to load plugin list $msg")
                }
        }
        if (fetchedPlugins.isEmpty() && listErrors.isNotEmpty()) {
            throw IllegalStateException("Failed to fetch plugins: ${listErrors.first()}")
        }
        return fetchedPlugins
    }

    private fun toPluginModel(
        site: SitePluginJson,
        resolvedRepoUrl: String,
        repositoryUuid: Uuid,
    ): Plugin? {
        val useJar = !site.jarUrl.isNullOrBlank()
        val rawUrl = (if (useJar) site.jarUrl else site.url)?.takeIf { it.isNotBlank() } ?: return null
        val resolvedPluginUrl = resolveRelativeUrl(resolvedRepoUrl, rawUrl)
        val chosenSize = if (useJar) site.jarFileSize ?: site.fileSize else site.fileSize
        val chosenHash = if (useJar) site.jarHash else site.fileHash
        val internalName = site.internalName?.takeIf { it.isNotBlank() }
            ?: site.name?.takeIf { it.isNotBlank() }
            ?: resolvedPluginUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                .ifBlank { return null }
        val displayName = site.name?.takeIf { it.isNotBlank() } ?: internalName
        val targetFile = File(pluginsDir, sanitizePluginFileName(internalName, resolvedPluginUrl))
        val existingPath = targetFile.takeIf { it.exists() }?.absolutePath
        if (existingPath != null) {
            getArchiveInfo(existingPath)
        }
        return Plugin(
            info = PluginInfo(
                name = displayName,
                internalName = internalName,
                version = site.version ?: 1,
                tvTypes = parseTvTypes(site.tvTypes).toPersistentList(),
                authors = site.authors.orEmpty().toPersistentList(),
                status = site.status ?: 1,
                iconUrl = site.iconUrl?.let { resolveRelativeUrl(resolvedRepoUrl, it) },
                language = site.language,
                description = site.description,
                repositoryUrl = site.repositoryUrl,
            ),
            source = PluginDownloadSource(
                size = chosenSize,
                internalName = internalName,
                pluginUrl = resolvedPluginUrl,
                repositoryUrl = resolvedRepoUrl,
                digest = DigestPair.parse(chosenHash),
            ),
            status = PluginStatus.Idle,
            downloadLocation = existingPath,
            repository = repositoryUuid,
        )
    }

    override fun getLocalPlugins(localUuid: Uuid): List<Plugin> {
        pluginsDir.mkdirs()
        val files = pluginsDir.listFiles { f ->
            f.isFile && (f.extension.equals("cs3", true) || f.extension.equals("jar", true))
        }?.sortedBy { it.name.lowercase() }.orEmpty()

        return files.map { file ->
            val info = getArchiveInfo(file.absolutePath)
            val displayName = info?.manifest?.name?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            Plugin(
                info = PluginInfo(
                    name = displayName,
                    internalName = file.nameWithoutExtension,
                    version = info?.manifest?.version ?: 1,
                    tvTypes = emptyList<TvType>().toPersistentList(),
                    authors = emptyList<String>().toPersistentList(),
                    status = if (info?.compatibility == PluginCompatibility.InvalidArchive) 0 else 1,
                    iconUrl = null,
                    language = null,
                    description = when (info?.compatibility) {
                        PluginCompatibility.JvmCompatible -> "JVM plugin (${info.classEntryCount} classes)"
                        PluginCompatibility.AndroidDexOnly -> "Android .cs3 (auto-translated via dex2jar)"
                        else -> info?.errorMessage ?: "Local plugin file"
                    },
                    repositoryUrl = null,
                ),
                source = null,
                status = PluginStatus.Idle,
                downloadLocation = file.absolutePath,
                repository = localUuid,
            )
        }
    }

    override suspend fun deletePlugin(location: String) = withContext(Dispatchers.IO) {
        unloadPlugin(location)
        val file = File(location)
        if (file.exists() && !file.delete()) {
            throw IllegalStateException("Could not delete plugin file: ${file.name}")
        }
        archiveInfoCache.remove(location)
        loadErrors.remove(location)
        providerNamesByPlugin.remove(location)
        _archiveInfos.value = archiveInfoCache.toMap()
        _pluginLoadErrors.value = loadErrors.toMap()
        _loadedProviderNames.value = providerNamesByPlugin.toMap()
    }

    override suspend fun deleteRepository(repository: RepositoryInfo) {
        repoLock.withLock {
            val next = _savedRepositories.value.filterNot { it.url == repository.url }
            persistRepos(next)
        }
    }

    override suspend fun downloadPlugin(
        source: PluginDownloadSource,
        downloadProgress: (Long, Long?) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        pluginsDir.mkdirs()
        val useProxy = settings.general.jsdelivrProxy.get()
        val resolvedUrl = RepositoryUrlParser.convertRawGitUrl(source.pluginUrl, useProxy)
        val targetFile = File(pluginsDir, sanitizePluginFileName(source.internalName, source.pluginUrl))
        val tempFile = File.createTempFile(targetFile.name, ".tmp", DesktopPaths.cacheDir)

        try {
            val response = app.get(resolvedUrl).okhttpResponse
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} downloading ${source.internalName}")
            }
            val body = response.body
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: source.size

            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        downloadProgress(downloaded, totalBytes)
                    }
                }
            }

            source.digest?.let { expected ->
                val algo = normalizeDigestAlgorithm(expected.algorithm)
                val actualBytes = MessageDigest.getInstance(algo).digest(tempFile.readBytes())
                if (!actualBytes.contentEquals(expected.digest)) {
                    throw IllegalStateException("Digest mismatch ($algo) for ${source.internalName}")
                }
            }

            unloadPlugin(targetFile.absolutePath)
            try {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }

            archiveInfoCache.remove(targetFile.absolutePath)
            loadErrors.remove(targetFile.absolutePath)
            _pluginLoadErrors.value = loadErrors.toMap()
            val info = getArchiveInfo(targetFile.absolutePath)
            if (info?.compatibility == PluginCompatibility.JvmCompatible ||
                info?.compatibility == PluginCompatibility.AndroidDexOnly
            ) {
                loadJvmPlugin(targetFile)
            }
            targetFile.absolutePath
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    override suspend fun updateRepositoryInfo(repository: RepositoryInfo) {
        repoLock.withLock {
            val existing = _savedRepositories.value
            val updated = existing.filterNot { it.url == repository.url } + SavedRepository(
                name = repository.name,
                url = repository.url,
                iconUrl = repository.iconUrl,
                description = repository.description,
                addedAtMs = existing.firstOrNull { it.url == repository.url }?.addedAtMs ?: System.currentTimeMillis(),
            )
            persistRepos(updated)
        }
    }

    /**
     * Imports a local `.jar` or `.cs3` plugin file into the desktop plugins directory
     * and attempts to translate (if DEX) and load it.
     */
    suspend fun importLocalPlugin(sourceFile: File): Result<PluginArchiveInfo> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "Plugin file does not exist." }
            pluginsDir.mkdirs()
            val target = File(pluginsDir, sourceFile.name)
            unloadPlugin(target.absolutePath)
            sourceFile.copyTo(target, overwrite = true)
            archiveInfoCache.remove(target.absolutePath)
            val info = requireNotNull(getArchiveInfo(target.absolutePath)) {
                "Could not inspect plugin archive: ${target.name}"
            }
            if (info.compatibility == PluginCompatibility.JvmCompatible ||
                info.compatibility == PluginCompatibility.AndroidDexOnly
            ) {
                loadJvmPlugin(target).getOrThrow()
            }
            info
        }
    }

    /**
     * Attempts to load all JVM and translatable Android `.cs3` plugin archives in [pluginsDir].
     */
    fun loadAllJvmPlugins(): Int {
        pluginsDir.mkdirs()
        var loaded = 0
        val files = pluginsDir.listFiles { f ->
            f.isFile && (f.extension.equals("cs3", true) || f.extension.equals("jar", true))
        }?.sortedBy { it.name.lowercase() }.orEmpty()
        for (file in files) {
            val info = getArchiveInfo(file.absolutePath)
            if (info?.compatibility == PluginCompatibility.JvmCompatible ||
                info?.compatibility == PluginCompatibility.AndroidDexOnly
            ) {
                if (loadJvmPlugin(file).isSuccess) {
                    loaded++
                }
            }
        }
        return loaded
    }

    fun loadJvmPlugin(file: File): Result<BasePlugin> = runCatching {
        val key = file.absolutePath
        loadedPlugins[key]?.let { return@runCatching it.first }

        val info = getArchiveInfo(key)
            ?: error("Could not inspect plugin archive")

        val jarFile = when (info.compatibility) {
            PluginCompatibility.JvmCompatible -> file
            PluginCompatibility.AndroidDexOnly -> DexPluginTranslator.toJvmJar(file).getOrThrow()
            PluginCompatibility.InvalidArchive ->
                error(info.errorMessage ?: "Archive is not a valid CloudStream plugin.")
        }

        val loader = URLClassLoader(arrayOf(jarFile.toURI().toURL()), this::class.java.classLoader)
        try {
            val className = info.manifest?.pluginClassName?.takeIf { it.isNotBlank() }
                ?: discoverPluginClassName(jarFile, loader)
                ?: error("Could not find a BasePlugin entry class in ${file.name}")
            val clazz = loader.loadClass(className)
            val instance = clazz.getDeclaredConstructor().newInstance()
            require(instance is BasePlugin) { "$className does not extend BasePlugin" }
            instance.filename = key
            try {
                if (instance is CloudStreamPlugin) {
                    instance.load(androidx.appcompat.app.AppCompatActivity())
                } else {
                    instance.load()
                }
            } finally {
                val registered = APIHolder.allProviders
                    .filter { it.sourcePlugin == key }
                    .map { it.name }
                if (registered.isNotEmpty()) {
                    providerNamesByPlugin[key] = registered
                    _loadedProviderNames.value = providerNamesByPlugin.toMap()
                }
                onProvidersChanged()
            }
            loadedPlugins[key] = instance to loader
            loadErrors.remove(key)
            _loadedPluginPaths.value = loadedPlugins.keys.toSet()
            _pluginLoadErrors.value = loadErrors.toMap()
            instance
        } catch (t: Throwable) {
            runCatching {
                val partial = APIHolder.allProviders.filter { it.sourcePlugin == key }
                if (partial.isNotEmpty()) {
                    partial.forEach { APIHolder.removePluginMapping(it) }
                    APIHolder.allProviders.removeAll(partial)
                    providerNamesByPlugin.remove(key)
                    _loadedProviderNames.value = providerNamesByPlugin.toMap()
                    onProvidersChanged()
                }
            }
            runCatching { loader.close() }
            val msg = formatLoadError(t)
            loadErrors[key] = msg
            _pluginLoadErrors.value = loadErrors.toMap()
            throw IllegalStateException(msg, t)
        }
    }.onFailure { err ->
        val key = file.absolutePath
        if (!loadErrors.containsKey(key)) {
            loadErrors[key] = formatLoadError(err)
            _pluginLoadErrors.value = loadErrors.toMap()
        }
    }

    fun unloadPlugin(location: String) {
        val entry = loadedPlugins.remove(location) ?: return
        runCatching { entry.first.beforeUnload() }
        runCatching {
            val toRemove = APIHolder.allProviders.filter { it.sourcePlugin == location }
            toRemove.forEach { APIHolder.removePluginMapping(it) }
            APIHolder.allProviders.removeAll(toRemove)
        }
        runCatching { entry.second.close() }
        providerNamesByPlugin.remove(location)
        _loadedPluginPaths.value = loadedPlugins.keys.toSet()
        _loadedProviderNames.value = providerNamesByPlugin.toMap()
        onProvidersChanged()
    }

    private fun discoverPluginClassName(jarFile: File, loader: URLClassLoader): String? {
        val candidates = mutableListOf<String>()
        runCatching {
            java.util.zip.ZipFile(jarFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !entry.name.endsWith(".class")) continue
                    val simple = entry.name.substringAfterLast('/')
                    if (simple.contains('$')) continue
                    candidates += entry.name.removeSuffix(".class").replace('/', '.')
                }
            }
        }
        // Check likely plugin classes first to avoid loading unnecessary provider classes
        val ordered = candidates.sortedByDescending { name ->
            when {
                name.endsWith("Plugin") -> 2
                name.contains("Plugin", ignoreCase = true) -> 1
                else -> 0
            }
        }
        for (name in ordered) {
            val match = runCatching {
                val cls = loader.loadClass(name)
                BasePlugin::class.java.isAssignableFrom(cls) &&
                    !java.lang.reflect.Modifier.isAbstract(cls.modifiers) &&
                    !cls.isInterface &&
                    cls.getDeclaredConstructor() != null
            }.getOrDefault(false)
            if (match) return name
        }
        return null
    }

    private fun formatLoadError(t: Throwable): String {
        val root = generateSequence(t) { it.cause }.lastOrNull() ?: t
        val raw = root.message?.takeIf { it.isNotBlank() } ?: root::class.simpleName ?: "Load failed"
        return when (root) {
            is NoClassDefFoundError -> "Missing Android/runtime class: $raw"
            is ClassNotFoundException -> "Class not found: $raw"
            is NoSuchMethodError -> "Incompatible API method: $raw"
            else -> raw
        }.take(240)
    }

    companion object {
        fun resolveRelativeUrl(baseUrl: String, candidate: String): String {
            val trimmed = candidate.trim().replace(" ", "%20")
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                return trimmed
            }
            return runCatching { URI(baseUrl.trim().replace(" ", "%20")).resolve(trimmed).toString() }.getOrDefault(trimmed)
        }

        fun normalizeDigestAlgorithm(raw: String): String = when (raw.lowercase().replace("-", "")) {
            "sha256" -> "SHA-256"
            "sha1" -> "SHA-1"
            "sha512" -> "SHA-512"
            "md5" -> "MD5"
            else -> raw.uppercase()
        }

        fun sanitizePluginFileName(internalName: String, url: String): String {
            val ext = when {
                url.substringBefore('?').endsWith(".jar", ignoreCase = true) -> ".jar"
                else -> ".cs3"
            }
            val safe = internalName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "plugin" }
            return if (safe.endsWith(ext, ignoreCase = true)) safe else "$safe$ext"
        }

        fun parseTvTypes(names: List<String>?): List<TvType> {
            if (names.isNullOrEmpty()) return listOf(TvType.Others)
            return names.mapNotNull { raw ->
                TvType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            }.ifEmpty { listOf(TvType.Others) }
        }
    }
}
