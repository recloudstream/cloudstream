package com.ruststream.app

import android.app.Activity
import dalvik.system.DexClassLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Android-only Tier 3 compatibility shim for CloudStream `.cs3` plugins.
 * Uses ART's built-in DexClassLoader to load `classes.dex` from verified `.cs3` archives.
 * Never compiled or shipped on desktop targets.
 */
class Cs3LoaderPlugin(private val activity: Activity) {
    private val loadedApis = ConcurrentHashMap<String, Any>()

    fun loadCs3(internalName: String, cs3Path: String): String {
        val file = File(cs3Path)
        require(file.exists()) { "cs3 file not found: $cs3Path" }

        val manifestJson = ZipFile(file).use { zip ->
            val entry = zip.getEntry("manifest.json")
                ?: error("manifest.json missing in $cs3Path")
            zip.getInputStream(entry).bufferedReader().readText()
        }
        val manifest = JSONObject(manifestJson)
        val pluginClassName = manifest.optString("pluginClassName")
            .ifBlank { error("manifest.json missing pluginClassName") }

        val optDir = File(activity.codeCacheDir, "cs3_dex_opt").apply { mkdirs() }
        val loader = DexClassLoader(file.absolutePath, optDir.absolutePath, null, activity.classLoader)
        val cls = loader.loadClass(pluginClassName)
        val instance = cls.getDeclaredConstructor().newInstance()
        loadedApis[internalName] = instance

        return JSONObject().apply {
            put("name", manifest.optString("name", internalName))
            put("mainUrl", manifest.optString("mainUrl", "https://localhost"))
            put("lang", manifest.optString("language", "en"))
            put("supportedTypes", manifest.optJSONArray("tvTypes") ?: JSONArray().put("Movie"))
            put("hasMainPage", true)
        }.toString()
    }

    fun getMainPage(internalName: String, page: Int, requestName: String, requestData: String): String {
        val api = loadedApis[internalName] ?: error("cs3 plugin `$internalName` not loaded")
        val method = api.javaClass.methods.firstOrNull { it.name == "getMainPage" }
            ?: return """{"items":[],"hasNext":false}"""
        val res = runCatching { method.invoke(api, page, requestData) }.getOrNull()
            ?: return """{"items":[],"hasNext":false}"""
        val items = JSONArray()
        val lists = readProp(res, "items") as? Iterable<*> ?: emptyList<Any>()
        for (listObj in lists) {
            if (listObj == null) continue
            val listArr = JSONArray()
            val inner = readProp(listObj, "list") as? Iterable<*> ?: emptyList<Any>()
            for (item in inner) {
                if (item != null) listArr.put(serializeSearchItem(internalName, item))
            }
            items.put(JSONObject().apply {
                put("name", readProp(listObj, "name")?.toString() ?: requestName)
                put("list", listArr)
                put("isHorizontalImages", readProp(listObj, "isHorizontalImages") == true)
            })
        }
        return JSONObject().apply {
            put("items", items)
            put("hasNext", readProp(res, "hasNext") == true)
        }.toString()
    }

    fun search(internalName: String, query: String, page: Int): String {
        val api = loadedApis[internalName] ?: error("cs3 plugin `$internalName` not loaded")
        val method = api.javaClass.methods.firstOrNull { it.name == "search" }
            ?: return "[]"
        val results = when (method.parameterCount) {
            1 -> method.invoke(api, query)
            2 -> method.invoke(api, query, page)
            else -> emptyList<Any>()
        } as? Iterable<*> ?: emptyList<Any>()

        val arr = JSONArray()
        for (item in results) {
            if (item != null) arr.put(serializeSearchItem(internalName, item))
        }
        return arr.toString()
    }

    fun load(internalName: String, url: String): String {
        val api = loadedApis[internalName] ?: error("cs3 plugin `$internalName` not loaded")
        val method = api.javaClass.methods.firstOrNull { it.name == "load" }
            ?: error("load() not found on $internalName")
        val res = method.invoke(api, url) ?: error("load() returned null")
        val epsArr = JSONArray()
        val eps = readProp(res, "episodes") as? Iterable<*> ?: emptyList<Any>()
        for (ep in eps) {
            if (ep == null) continue
            epsArr.put(JSONObject().apply {
                put("data", readProp(ep, "data")?.toString() ?: "")
                put("name", readProp(ep, "name")?.toString())
                put("season", readProp(ep, "season"))
                put("episode", readProp(ep, "episode"))
            })
        }
        return JSONObject().apply {
            put("name", readProp(res, "name")?.toString() ?: "Untitled")
            put("url", readProp(res, "url")?.toString() ?: url)
            put("apiName", internalName)
            put("type", readProp(res, "type")?.toString() ?: "Movie")
            put("plot", readProp(res, "plot")?.toString())
            put("posterUrl", readProp(res, "posterUrl")?.toString())
            put("episodes", epsArr)
        }.toString()
    }

    fun loadLinks(internalName: String, data: String): String {
        val api = loadedApis[internalName] ?: error("cs3 plugin `$internalName` not loaded")
        val method = api.javaClass.methods.firstOrNull { it.name == "loadLinks" }
            ?: return "[]"
        val links = mutableListOf<JSONObject>()
        val cb: (Any?) -> Unit = { link ->
            if (link != null) {
                links.add(JSONObject().apply {
                    put("source", readProp(link, "source")?.toString() ?: internalName)
                    put("name", readProp(link, "name")?.toString() ?: "Stream")
                    put("url", readProp(link, "url")?.toString() ?: "")
                    put("referer", readProp(link, "referer")?.toString() ?: "")
                    put("quality", (readProp(link, "quality") as? Number)?.toInt() ?: 0)
                    put("isM3u8", readProp(link, "isM3u8") == true)
                })
            }
        }
        runCatching { method.invoke(api, data, false, cb, cb) }
        return JSONArray(links).toString()
    }

    private fun serializeSearchItem(internalName: String, item: Any): JSONObject =
        JSONObject().apply {
            put("name", readProp(item, "name") ?: "")
            put("url", readProp(item, "url") ?: "")
            put("apiName", internalName)
            put("type", readProp(item, "type")?.toString() ?: "Movie")
            put("posterUrl", readProp(item, "posterUrl"))
        }

    private fun readProp(obj: Any, field: String): Any? {
        val getter = "get${field.replaceFirstChar { it.uppercase() }}"
        return runCatching { obj.javaClass.getMethod(getter).invoke(obj) }
            .recoverCatching { obj.javaClass.getField(field).get(obj) }
            .getOrNull()
    }
}
