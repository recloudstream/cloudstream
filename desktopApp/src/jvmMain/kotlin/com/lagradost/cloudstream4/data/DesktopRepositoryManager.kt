package com.lagradost.cloudstream4.data

import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.plugins.BasePlugin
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

    private val _archiveInfos = MutableStateFlow<Map<String, PluginArchiveInfo>>(emptyMap())
    val archiveInfos: StateFlow<Map<String, PluginArchiveInfo>> = _archiveInfos.asStateFlow()

    private val _loadedPluginPaths = MutableStateFlow<Set<String>>(emptySet())
    val loadedPluginPaths: StateFlow<Set<String>> = _loadedPluginPaths.asStateFlow()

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
        val useProxy = settings.general.jsdelivrProxy.get()
        val resolvedUrl = RepositoryUrlParser.resolveRepoUrl(repository.url)
            ?: throw IllegalArgumentException("Invalid repository URL or shortcode: ${repository.url}")

        val manifestText = app.get(RepositoryUrlParser.convertRawGitUrl(resolvedUrl, useProxy)).text
        val manifest = DesktopStorage.json.decodeFromString<RepoManifestJson>(manifestText)

        val updatedInfo = RepositoryInfo(
            iconUrl = manifest.iconUrl ?: repository.iconUrl,
            name = manifest.name.ifBlank { repository.name },
            url = resolvedUrl,
            description = manifest.description ?: repository.description,
        )

        val fetchedPlugins = coroutineScope {
            manifest.pluginLists.map { listUrl ->
                async(Dispatchers.IO) {
                    runCatching {
                        val listText = app.get(RepositoryUrlParser.convertRawGitUrl(listUrl, useProxy)).text
                        DesktopStorage.json.decodeFromString<List<SitePluginJson>>(listText)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }

        val plugins = fetchedPlugins.map { site ->
            val sanitizedName = sanitizePluginFileName(site.internalName, site.url)
            val targetFile = File(pluginsDir, sanitizedName)
            val existingPath = targetFile.takeIf { it.exists() }?.absolutePath
            if (existingPath != null) {
                getArchiveInfo(existingPath)
            }
            Plugin(
                info = PluginInfo(
                    name = site.name,
                    internalName = site.internalName,
                    version = site.version,
                    tvTypes = parseTvTypes(site.tvTypes).toPersistentList(),
                    authors = site.authors.toPersistentList(),
                    status = site.status,
                    iconUrl = site.iconUrl,
                    language = site.language,
                    description = site.description,
                    repositoryUrl = site.repositoryUrl,
                ),
                source = PluginDownloadSource(
                    size = site.fileSize,
                    internalName = site.internalName,
                    pluginUrl = site.url,
                    repositoryUrl = resolvedUrl,
                    digest = DigestPair.parse(site.fileHash),
                ),
                status = PluginStatus.Idle,
                downloadLocation = existingPath,
                repository = repositoryUuid,
            )
        }

        updatedInfo to plugins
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
                        PluginCompatibility.AndroidDexOnly -> "Android-only .cs3 (DEX bytecode, cannot run natively on JVM desktop)"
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
        _archiveInfos.value = archiveInfoCache.toMap()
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
                val actualBytes = MessageDigest.getInstance(expected.algorithm.uppercase())
                    .digest(tempFile.readBytes())
                if (!actualBytes.contentEquals(expected.digest)) {
                    throw IllegalStateException("SHA digest mismatch for ${source.internalName}")
                }
            }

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
            val info = getArchiveInfo(targetFile.absolutePath)
            if (info?.compatibility == PluginCompatibility.JvmCompatible) {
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
     * and attempts to load it if it contains JVM bytecode.
     */
    suspend fun importLocalPlugin(sourceFile: File): Result<PluginArchiveInfo> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "Plugin file does not exist." }
            pluginsDir.mkdirs()
            val target = File(pluginsDir, sourceFile.name)
            sourceFile.copyTo(target, overwrite = true)
            archiveInfoCache.remove(target.absolutePath)
            val info = getArchiveInfo(target.absolutePath)!!
            if (info.compatibility == PluginCompatibility.JvmCompatible) {
                loadJvmPlugin(target).getOrThrow()
            }
            info
        }
    }

    /**
     * Attempts to load all JVM-compatible plugin archives currently present in [pluginsDir].
     */
    fun loadAllJvmPlugins(): Int {
        pluginsDir.mkdirs()
        var loaded = 0
        val files = pluginsDir.listFiles { f ->
            f.isFile && (f.extension.equals("cs3", true) || f.extension.equals("jar", true))
        }.orEmpty()
        for (file in files) {
            val info = getArchiveInfo(file.absolutePath)
            if (info?.compatibility == PluginCompatibility.JvmCompatible) {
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
        require(info.compatibility == PluginCompatibility.JvmCompatible) {
            when (info.compatibility) {
                PluginCompatibility.AndroidDexOnly ->
                    "This .cs3 plugin only contains Android Dalvik bytecode (classes.dex) and requires Android runtime."
                else -> info.errorMessage ?: "Archive is not a valid JVM CloudStream plugin."
            }
        }
        val className = info.manifest?.pluginClassName?.takeIf { it.isNotBlank() }
            ?: error("manifest.json is missing pluginClassName")

        val loader = URLClassLoader(arrayOf(file.toURI().toURL()), this::class.java.classLoader)
        try {
            val clazz = loader.loadClass(className)
            val instance = clazz.getDeclaredConstructor().newInstance()
            require(instance is BasePlugin) { "$className does not extend BasePlugin" }
            instance.filename = key
            instance.load()
            loadedPlugins[key] = instance to loader
            _loadedPluginPaths.value = loadedPlugins.keys.toSet()
            onProvidersChanged()
            instance
        } catch (t: Throwable) {
            runCatching { loader.close() }
            throw t
        }
    }

    fun unloadPlugin(location: String) {
        val entry = loadedPlugins.remove(location) ?: return
        runCatching { entry.first.beforeUnload() }
        runCatching { entry.second.close() }
        _loadedPluginPaths.value = loadedPlugins.keys.toSet()
        onProvidersChanged()
    }

    companion object {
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
