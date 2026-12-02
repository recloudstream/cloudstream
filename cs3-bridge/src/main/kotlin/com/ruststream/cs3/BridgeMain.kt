package com.ruststream.cs3

import android.content.Context
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.googlecode.d2j.dex.Dex2jar
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.URLClassLoader
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import kotlin.system.exitProcess

private val mapper = jacksonObjectMapper()
    .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

private data class BridgeRequest(
    val id: Long,
    val op: String,
    val path: String,
    val page: Int = 1,
    val query: String = "",
    val url: String = "",
    val data: String = "",
    val requestName: String = "",
    val requestData: String = "",
    val horizontalImages: Boolean = false,
)

private data class BridgeResponse(
    val id: Long,
    val ok: Boolean,
    val result: Any? = null,
    val error: String? = null,
)

private val loadedApis = ConcurrentHashMap<String, MainAPI>()
private val stubContext = Context()

private fun ensureJarFromCs3(cs3Path: String): Pair<File, String?> {
    val cs3File = File(cs3Path)
    require(cs3File.exists()) { "Missing .cs3 file: $cs3Path" }

    val jarFile = File(cs3File.parentFile, cs3File.nameWithoutExtension + ".v2.jar")
    var pluginClassName: String? = null
    var dexBytes: ByteArray? = null

    ZipFile(cs3File).use { zip ->
        zip.getEntry("plugin.json")?.let { entry ->
            val manifest = mapper.readValue<BasePlugin.Manifest>(zip.getInputStream(entry))
            pluginClassName = manifest.pluginClassName
        }
        if (!jarFile.exists() || jarFile.lastModified() < cs3File.lastModified() || jarFile.length() == 0L) {
            val dexEntry = zip.getEntry("classes.dex")
                ?: error("No classes.dex inside ${cs3File.name}")
            dexBytes = zip.getInputStream(dexEntry).readBytes()
        }
    }

    if (dexBytes != null) {
        Dex2jar.from(dexBytes).dontSanitizeNames(true).to(jarFile.toPath())
    }
    return jarFile to pluginClassName
}

private fun loadApi(cs3Path: String): MainAPI {
    loadedApis[cs3Path]?.let { return it }

    val (jarFile, pluginClassName) = ensureJarFromCs3(cs3Path)
    val loader = URLClassLoader(arrayOf(jarFile.toURI().toURL()), MainAPI::class.java.classLoader)

    val beforeCount = APIHolder.allProviders.size
    if (!pluginClassName.isNullOrBlank()) {
        val cls = loader.loadClass(pluginClassName)
        val instance = cls.getDeclaredConstructor().newInstance()
        when (instance) {
            is Plugin -> {
                instance.filename = cs3Path
                instance.load(stubContext)
            }
            is BasePlugin -> {
                instance.filename = cs3Path
                instance.load()
            }
            is MainAPI -> {
                APIHolder.allProviders.add(instance)
            }
        }
    }

    val api = if (APIHolder.allProviders.size > beforeCount) {
        APIHolder.allProviders.last()
    } else {
        // Fallback: scan JAR entries for a Plugin/BasePlugin or MainAPI subclass if plugin.json is absent
        loadFromJarScan(jarFile, loader, cs3Path, beforeCount)
            ?: error("No MainAPI provider registered by $cs3Path")
    }

    loadedApis[cs3Path] = api
    return api
}

private fun loadFromJarScan(
    jarFile: File,
    loader: ClassLoader,
    cs3Path: String,
    beforeCount: Int,
): MainAPI? {
    var firstMainApi: Class<*>? = null
    ZipFile(jarFile).use { zip ->
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.name.endsWith(".class") || entry.name.contains('$')) continue
            val className = entry.name.removeSuffix(".class").replace('/', '.')
            val cls = runCatching { Class.forName(className, false, loader) }.getOrNull() ?: continue
            if (cls.isInterface || java.lang.reflect.Modifier.isAbstract(cls.modifiers)) continue

            if (BasePlugin::class.java.isAssignableFrom(cls)) {
                val plugin = cls.getDeclaredConstructor().newInstance()
                when (plugin) {
                    is Plugin -> {
                        plugin.filename = cs3Path
                        plugin.load(stubContext)
                    }
                    is BasePlugin -> {
                        plugin.filename = cs3Path
                        plugin.load()
                    }
                }
                if (APIHolder.allProviders.size > beforeCount) {
                    return APIHolder.allProviders.last()
                }
            } else if (firstMainApi == null && MainAPI::class.java.isAssignableFrom(cls)) {
                firstMainApi = cls
            }
        }
    }
    return firstMainApi?.getDeclaredConstructor()?.newInstance() as? MainAPI
}

private fun mapSearchResponse(item: SearchResponse): Map<String, Any?> = mapOf(
    "name" to item.name,
    "url" to item.url,
    "apiName" to item.apiName,
    "type" to (item.type?.name ?: "Others"),
    "posterUrl" to item.posterUrl,
    "posterHeaders" to (item.posterHeaders ?: emptyMap<String, String>()),
    "quality" to item.quality?.name,
    "year" to null,
)

private fun mapEpisode(ep: Episode): Map<String, Any?> = mapOf(
    "data" to ep.data,
    "name" to ep.name,
    "season" to ep.season,
    "episode" to ep.episode,
    "posterUrl" to ep.posterUrl,
    "description" to ep.description,
    "runTime" to ep.runTime,
    "airDate" to ep.date,
)

private fun mapLoadResponse(res: LoadResponse): Map<String, Any?> {
    val episodes: List<Map<String, Any?>> = when (res) {
        is TvSeriesLoadResponse -> res.episodes.map(::mapEpisode)
        is AnimeLoadResponse -> res.episodes.values.flatten().map(::mapEpisode)
        is MovieLoadResponse -> listOf(
            mapOf("data" to res.dataUrl, "name" to res.name, "season" to 1, "episode" to 1)
        )
        is LiveStreamLoadResponse -> listOf(
            mapOf("data" to res.dataUrl, "name" to res.name, "season" to 1, "episode" to 1)
        )
        is TorrentLoadResponse -> listOf(
            mapOf("data" to res.torrent, "name" to res.name, "season" to 1, "episode" to 1)
        )
        else -> emptyList()
    }
    val streamUrl = when (res) {
        is MovieLoadResponse -> res.dataUrl
        is LiveStreamLoadResponse -> res.dataUrl
        else -> null
    }
    return mapOf(
        "name" to res.name,
        "url" to res.url,
        "apiName" to res.apiName,
        "type" to res.type.name,
        "posterUrl" to res.posterUrl,
        "backgroundPosterUrl" to res.backgroundPosterUrl,
        "plot" to res.plot,
        "year" to res.year,
        "tags" to (res.tags ?: emptyList<String>()),
        "duration" to res.duration,
        "recommendations" to (res.recommendations?.map(::mapSearchResponse) ?: emptyList()),
        "episodes" to episodes,
        "streamUrl" to streamUrl,
    )
}

private fun mapExtractorLink(link: ExtractorLink): Map<String, Any?> = mapOf(
    "source" to link.source,
    "name" to link.name,
    "url" to link.url,
    "referer" to link.referer,
    "quality" to link.quality,
    "isM3u8" to link.isM3u8,
    "isDash" to link.isDash,
    "headers" to link.getAllHeaders(),
)

private fun handleRequest(req: BridgeRequest): Any? = runBlocking {
    val api = loadApi(req.path)
    when (req.op) {
        "load_plugin" -> mapOf(
            "name" to api.name,
            "mainUrl" to api.mainUrl,
            "lang" to api.lang,
            "supportedTypes" to api.supportedTypes.map { it.name },
            "hasMainPage" to api.hasMainPage,
        )
        "get_main_page" -> {
            val mpReq = if (req.requestData.isBlank()) {
                val first = api.mainPage.firstOrNull()
                MainPageRequest(first?.name ?: "", first?.data ?: "", first?.horizontalImages ?: false)
            } else {
                MainPageRequest(req.requestName, req.requestData, req.horizontalImages)
            }
            val resp = api.getMainPage(req.page, mpReq)
            mapOf(
                "items" to (resp?.items?.map { list ->
                    mapOf(
                        "name" to list.name,
                        "list" to list.list.map(::mapSearchResponse),
                        "isHorizontalImages" to list.isHorizontalImages,
                    )
                } ?: emptyList()),
                "hasNext" to (resp?.hasNext ?: false),
            )
        }
        "search" -> {
            val hits = api.search(req.query, req.page)?.items ?: emptyList()
            hits.map(::mapSearchResponse)
        }
        "load" -> {
            val detail = api.load(req.url) ?: error("Provider returned null for ${req.url}")
            mapLoadResponse(detail)
        }
        "load_links" -> {
            val links = mutableListOf<Map<String, Any?>>()
            api.loadLinks(
                data = req.data,
                isCasting = false,
                subtitleCallback = {},
                callback = { link -> links.add(mapExtractorLink(link)) },
            )
            links
        }
        else -> error("Unknown op: ${req.op}")
    }
}

fun main() {
    val jsonOut = java.io.PrintStream(System.out, true, Charsets.UTF_8)
    System.setOut(System.err)
    val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
    while (true) {
        val line = reader.readLine() ?: break
        if (line.isBlank()) continue
        var reqId = 0L
        val response = try {
            val req = mapper.readValue<BridgeRequest>(line)
            reqId = req.id
            val result = handleRequest(req)
            BridgeResponse(id = reqId, ok = true, result = result)
        } catch (t: Throwable) {
            t.printStackTrace(System.err)
            val root = generateSequence(t) { it.cause }.last()
            val msg = listOfNotNull(t.message, root.takeIf { it !== t }?.let { "${it.javaClass.simpleName}: ${it.message}" })
                .joinToString(" -> ")
                .ifBlank { t.javaClass.simpleName }
            BridgeResponse(id = reqId, ok = false, error = msg)
        }
        jsonOut.println(mapper.writeValueAsString(response))
        jsonOut.flush()
    }
    exitProcess(0)
}
