package com.lagradost.cloudstream4

import com.lagradost.cloudstream4.data.DesktopBackup
import com.lagradost.cloudstream4.data.DesktopDownloadManager
import com.lagradost.cloudstream4.data.DesktopRepositoryManager
import com.lagradost.cloudstream4.data.DesktopStorage
import com.lagradost.cloudstream4.data.LibraryStore
import com.lagradost.cloudstream4.data.M3uPlaylistParser
import com.lagradost.cloudstream4.data.PluginArchiveInspector
import com.lagradost.cloudstream4.data.PluginCompatibility
import com.lagradost.cloudstream4.data.RepositoryUrlParser
import com.lagradost.cloudstream4.data.WatchHistoryEntry
import com.lagradost.cloudstream4.data.WatchStatus
import com.lagradost.cloudstream4.player.DetectedPlayer
import com.lagradost.cloudstream4.player.ExternalPlayerLauncher
import com.lagradost.cloudstream4.player.PlaybackRequest
import com.mihon.common.preference.JvmPreferenceStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCoreTest {

    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    @Test
    fun jvmPreferenceStorePersistsAndEmitsChanges() = runTest {
        val file = File(tempDir("cs-prefs"), "prefs.properties")
        val store = JvmPreferenceStore(file)

        val theme = store.getString("app_theme_key", "Dark")
        val parallel = store.getInt("parallel_key", 3)
        val tags = store.getStringSet("tags_key", emptySet())
        val enabled = store.getBoolean("enabled_key", false)

        assertEquals("Dark", theme.get())
        theme.set("Dracula")
        parallel.set(5)
        tags.set(setOf("en,fr", "ja", "hi there"))
        enabled.set(true)

        assertEquals("Dracula", theme.changes().first())
        assertTrue(file.exists())

        // Reload from disk in a fresh store instance
        val reloaded = JvmPreferenceStore(file)
        assertEquals("Dracula", reloaded.getString("app_theme_key", "Dark").get())
        assertEquals(5, reloaded.getInt("parallel_key", 3).get())
        assertEquals(setOf("en,fr", "ja", "hi there"), reloaded.getStringSet("tags_key", emptySet()).get())
        assertTrue(reloaded.getBoolean("enabled_key", false).get())

        reloaded.getString("app_theme_key").delete()
        assertFalse(reloaded.getString("app_theme_key").isSet())
    }

    @Test
    fun repositoryUrlParserHandlesSchemesAndProxy() {
        assertEquals(
            "https://example.com/repo.json",
            RepositoryUrlParser.normalizeUrl("  https://example.com/repo.json  ")
        )
        assertEquals(
            "https://example.com/repo.json",
            RepositoryUrlParser.normalizeUrl("cloudstreamrepo://example.com/repo.json")
        )
        assertEquals(
            "https://example.com/repo.json",
            RepositoryUrlParser.normalizeUrl("https://cs.repo/?example.com/repo.json")
        )
        assertNull(RepositoryUrlParser.normalizeUrl("megarepo"))
        assertTrue(RepositoryUrlParser.isShortcode("megarepo"))
        assertTrue(RepositoryUrlParser.isShortcode("!pycode"))
        assertFalse(RepositoryUrlParser.isShortcode("https://example.com"))

        val rawGit = "https://raw.githubusercontent.com/user/repo/main/repo.json"
        assertEquals(rawGit, RepositoryUrlParser.convertRawGitUrl(rawGit, useJsDelivrProxy = false))
        assertEquals(
            "https://cdn.jsdelivr.net/gh/user/repo@main/repo.json",
            RepositoryUrlParser.convertRawGitUrl(rawGit, useJsDelivrProxy = true)
        )
    }

    @Test
    fun pluginArchiveInspectorDistinguishesJvmAndAndroidDex() {
        val dir = tempDir("cs-plugins")

        val jvmJar = File(dir, "sample-jvm.jar")
        ZipOutputStream(jvmJar.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"name":"SampleJVM","pluginClassName":"com.example.SamplePlugin","version":3}""".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/example/SamplePlugin.class"))
            zos.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
            zos.closeEntry()
        }
        val jvmInfo = PluginArchiveInspector.inspect(jvmJar)
        assertEquals(PluginCompatibility.JvmCompatible, jvmInfo.compatibility)
        assertEquals("SampleJVM", jvmInfo.manifest?.name)
        assertEquals(1, jvmInfo.classEntryCount)
        assertEquals(0, jvmInfo.dexEntryCount)

        val androidCs3 = File(dir, "sample-android.cs3")
        ZipOutputStream(androidCs3.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("""{"name":"SampleAndroid","pluginClassName":"com.example.DexPlugin","version":2}""".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()
        }
        val androidInfo = PluginArchiveInspector.inspect(androidCs3)
        assertEquals(PluginCompatibility.AndroidDexOnly, androidInfo.compatibility)
        assertEquals(0, androidInfo.classEntryCount)
        assertEquals(1, androidInfo.dexEntryCount)

        val badZip = File(dir, "empty.cs3").apply { writeText("not a zip") }
        assertEquals(PluginCompatibility.InvalidArchive, PluginArchiveInspector.inspect(badZip).compatibility)
    }

    @Test
    fun libraryStoreTracksStatusEpisodesHistoryAndBackup() {
        val dir = tempDir("cs-lib")
        val libFile = File(dir, "library.json")
        val store = LibraryStore(libFile)

        store.setWatchStatus(
            apiName = "TMDB Discovery",
            url = "https://www.themoviedb.org/tv/1",
            title = "Example Show",
            type = "TvSeries",
            posterUrl = null,
            year = 2025,
            score = 8.7,
            status = WatchStatus.PlanToWatch,
            totalEpisodes = 10,
        )
        val id = store.itemId("TMDB Discovery", "https://www.themoviedb.org/tv/1")
        assertNotNull(store.getItem(id))

        store.recordHistory(
            WatchHistoryEntry(
                itemId = id,
                title = "Example Show",
                url = "https://www.themoviedb.org/tv/1",
                apiName = "TMDB Discovery",
                type = "TvSeries",
                episodeKey = "S1E1",
                episodeLabel = "S1E1 Pilot",
            )
        )
        // Playing an episode auto-promotes PlanToWatch -> Watching and marks watched
        val after = store.getItem(id)!!
        assertEquals(WatchStatus.Watching, after.status)
        assertTrue("S1E1" in after.watchedEpisodes)

        store.addSearchQuery("Inception")
        store.addSearchQuery("Interstellar")
        store.addSearchQuery("inception")
        assertEquals(listOf("inception", "Interstellar"), store.snapshot.value.searchHistory)

        // Backup round-trip
        val backupFile = File(dir, "backup.json")
        DesktopStorage.writeJsonAtomic(backupFile, DesktopBackup(library = store.snapshot.value))
        val parsed = DesktopStorage.readJson(backupFile, DesktopBackup())
        assertEquals(1, parsed.library.items.size)
        assertEquals(1, parsed.library.history.size)

        // Persist reload
        val reloaded = LibraryStore(libFile)
        assertEquals(1, reloaded.snapshot.value.items.size)
        assertTrue("S1E1" in reloaded.getItem(id)!!.watchedEpisodes)
    }

    @Test
    fun m3uPlaylistParserExtractsMetadataAndHeaders() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-name="News 24" tvg-logo="https://img/news.png" group-title="News",News HD
            #EXTVLCOPT:http-referrer=https://example.com/
            #EXTVLCOPT:http-user-agent=CustomAgent/1.0
            https://streams.example.com/news.m3u8
            #EXTINF:-1 group-title="Sports",Sports One
            https://streams.example.com/sports.mp4
            #EXTINF:-1,Invalid Entry
            ftp://ignored.example.com/file.mp4
        """.trimIndent()

        val channels = M3uPlaylistParser.parse(sample)
        assertEquals(2, channels.size)
        assertEquals("News HD", channels[0].name)
        assertEquals("News", channels[0].group)
        assertEquals("https://img/news.png", channels[0].logoUrl)
        assertEquals("https://example.com/", channels[0].headers["Referer"])
        assertEquals("CustomAgent/1.0", channels[0].headers["User-Agent"])
        assertEquals("Sports One", channels[1].name)
        assertEquals("Sports", channels[1].group)
    }

    @Test
    fun externalPlayerBuildsAccurateCommands() {
        val request = PlaybackRequest(
            url = "https://cdn.example.com/video.m3u8",
            title = "Test Movie",
            referer = "https://example.com/",
            userAgent = "MyAgent/1.0",
            subtitleUrl = "https://cdn.example.com/sub.vtt",
            startPositionSeconds = 125,
            fullscreen = true,
        )

        val mpvArgs = ExternalPlayerLauncher.buildCommand(
            DetectedPlayer(DesktopPlayerKind.Mpv, """C:\Program Files\mpv\mpv.exe""", "MPV"),
            request,
        )
        assertTrue(mpvArgs.contains("--force-media-title=Test Movie"))
        assertTrue(mpvArgs.contains("--fullscreen"))
        assertTrue(mpvArgs.contains("--referrer=https://example.com/"))
        assertTrue(mpvArgs.contains("--user-agent=MyAgent/1.0"))
        assertTrue(mpvArgs.contains("--sub-file=https://cdn.example.com/sub.vtt"))
        assertTrue(mpvArgs.contains("--start=125"))
        assertEquals(request.url, mpvArgs.last())

        val vlcArgs = ExternalPlayerLauncher.buildCommand(
            DetectedPlayer(DesktopPlayerKind.Vlc, "vlc.exe", "VLC"),
            request,
        )
        assertTrue(vlcArgs.contains("--http-referrer=https://example.com/"))
        assertTrue(vlcArgs.contains("--start-time=125"))

        val mpvCmd = ExternalPlayerLauncher.buildMpvCommandString(request)
        assertTrue(mpvCmd.startsWith("mpv "))
        assertTrue(mpvCmd.contains("\"--force-media-title=Test Movie\""))
    }

    @Test
    fun downloadManagerHelpersWorkCorrectly() {
        assertTrue(DesktopDownloadManager.isHlsUrl("https://a.com/master.m3u8?token=123"))
        assertFalse(DesktopDownloadManager.isHlsUrl("https://a.com/movie.mp4"))
        assertEquals("ts", DesktopDownloadManager.guessExtension("https://a.com/master.m3u8", true))
        assertEquals("mkv", DesktopDownloadManager.guessExtension("https://a.com/movie.mkv?x=1", false))
        assertEquals("My_Video_ 1_.mp4", DesktopDownloadManager.sanitizeFileName("My:Video/ 1?.mp4"))
        assertEquals("1.0 KB", DesktopDownloadManager.formatBytes(1024L))
        assertEquals("2.5 MB/s", DesktopDownloadManager.formatSpeed((2.5 * 1024 * 1024).toLong()))

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()
        assertEquals(
            "https://cdn.example.com/video/high/index.m3u8",
            DesktopDownloadManager.pickBestHlsVariant("https://cdn.example.com/video/master.m3u8", master)
        )

        val media = """
            #EXTM3U
            #EXTINF:4.0,
            seg_001.ts
            #EXTINF:4.0,
            https://other.example.com/seg_002.ts
        """.trimIndent()
        assertEquals(
            listOf("https://cdn.example.com/high/seg_001.ts", "https://other.example.com/seg_002.ts"),
            DesktopDownloadManager.parseHlsSegments("https://cdn.example.com/high/index.m3u8", media)
        )
        assertEquals(
            "SamplePlugin.jar",
            DesktopRepositoryManager.sanitizePluginFileName("SamplePlugin", "https://x.com/p.jar?v=1")
        )
    }

    @Test
    fun storageDecodeJsonHandlesBomLenientAndNullableFields() {
        val raw = "\uFEFF" + """
            {
              "name": null,
              "pluginLists": ["./plugins.json"]
            }
        """.trimIndent()
        val manifest = DesktopStorage.decodeJson<com.lagradost.cloudstream4.data.RepoManifestJson>(raw)
        assertNull(manifest.name)
        assertEquals(listOf("./plugins.json"), manifest.pluginLists)

        val pluginListRaw = "\uFEFF" + """
            [
              {
                "url": "plugin.cs3",
                "name": "Example",
                "internalName": null,
                "version": null,
                "status": null,
                "authors": null,
                "tvTypes": ["Movie", "UnknownType"]
              }
            ]
        """.trimIndent()
        val plugins = DesktopStorage.decodeJson<List<com.lagradost.cloudstream4.data.SitePluginJson>>(pluginListRaw)
        assertEquals(1, plugins.size)
        assertEquals("plugin.cs3", plugins[0].url)
        assertEquals("Example", plugins[0].name)
        assertNull(plugins[0].internalName)
        assertEquals(listOf(com.lagradost.cloudstream3.TvType.Movie), DesktopRepositoryManager.parseTvTypes(plugins[0].tvTypes))
    }

    @Test
    fun repositoryManagerResolvesUrlsAndNormalizesDigests() {
        assertEquals(
            "https://example.com/repo/plugins.json",
            DesktopRepositoryManager.resolveRelativeUrl("https://example.com/repo/repo.json", "plugins.json")
        )
        assertEquals(
            "https://example.com/repo/plugins/foo.cs3",
            DesktopRepositoryManager.resolveRelativeUrl("https://example.com/repo/repo.json", "./plugins/foo.cs3")
        )
        assertEquals(
            "https://cdn.other.org/foo.cs3",
            DesktopRepositoryManager.resolveRelativeUrl("https://example.com/repo/repo.json", "https://cdn.other.org/foo.cs3")
        )
        assertEquals("SHA-256", DesktopRepositoryManager.normalizeDigestAlgorithm("sha256"))
        assertEquals("SHA-256", DesktopRepositoryManager.normalizeDigestAlgorithm("SHA-256"))
        assertEquals("SHA-1", DesktopRepositoryManager.normalizeDigestAlgorithm("sha1"))
        assertEquals("SHA-512", DesktopRepositoryManager.normalizeDigestAlgorithm("sha-512"))
        assertEquals("MD5", DesktopRepositoryManager.normalizeDigestAlgorithm("md5"))
    }

    @Test
    fun androidAndCloudStreamShimsWorkOnJvm() {
        val cf = com.lagradost.cloudstream3.network.CloudflareKiller()
        val cookies = com.lagradost.cloudstream3.network.CloudflareKiller.parseCookieMap("cf_clearance=abc123; __cf_bm=xyz")
        assertEquals(mapOf("cf_clearance" to "abc123", "__cf_bm" to "xyz"), cookies)
        cf.savedCookies["example.com"] = cookies
        assertEquals("cf_clearance=abc123; __cf_bm=xyz", cf.getCookieHeaders("https://example.com/page")["cookie"])

        val ddos = com.lagradost.cloudstream3.network.DdosGuardKiller(alwaysBypass = true)
        assertTrue(ddos.savedCookiesMap.isEmpty())

        assertEquals("Hello world", android.text.Html.fromHtml("<p>Hello <b>world</b></p>").toString())
        assertEquals("a &amp; b &lt;c&gt;", android.text.Html.escapeHtml("a & b <c>"))
        assertEquals("mp4", android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType("video/mp4"))
        assertEquals("m3u8", android.webkit.MimeTypeMap.getFileExtensionFromUrl("https://cdn.test/live/index.m3u8?token=1"))

        com.lagradost.cloudstream3.CloudStreamApp.setKeyClass("shim_test_key", "stored_val")
        assertEquals(
            "stored_val",
            com.lagradost.cloudstream3.CloudStreamApp.getKeyClass("shim_test_key", String::class.java)
        )
        com.lagradost.cloudstream3.CloudStreamApp.removeKey("shim_test_key")
        assertNull(com.lagradost.cloudstream3.CloudStreamApp.getKeyClass("shim_test_key", String::class.java))
        assertNotNull(com.lagradost.cloudstream3.CloudStreamApp.context)
        assertNull(com.lagradost.cloudstream3.CommonActivity.activity)
        com.lagradost.cloudstream3.CommonActivity.showToast("test")
        assertNotNull(androidx.appcompat.app.AppCompatActivity().getSupportFragmentManager())

        val jarEntry = DesktopStorage.decodeJson<com.lagradost.cloudstream4.data.SitePluginJson>(
            """{"url":"https://x.com/p.cs3","jarUrl":"https://x.com/p.jar","jarFileSize":1234,"jarHash":"sha256-deadbeef","name":"Demo"}"""
        )
        assertEquals("https://x.com/p.jar", jarEntry.jarUrl)
        assertEquals(1234L, jarEntry.jarFileSize)
        assertEquals("sha256-deadbeef", jarEntry.jarHash)

        val syncRepo = com.lagradost.cloudstream3.syncproviders.SyncRepo(
            com.lagradost.cloudstream3.syncproviders.AccountManager.simklApi
        )
        assertNull(syncRepo.authUser())
        assertEquals(com.lagradost.cloudstream3.syncproviders.SyncIdName.Simkl, syncRepo.syncIdName)
        assertEquals("Vidguardto2", com.lagradost.cloudstream3.extractors.Vidguardto2().name)
        assertEquals("Vidguardto", com.lagradost.cloudstream3.extractors.Vidguardto().name)
        assertEquals("Okrulink", com.lagradost.cloudstream3.extractors.Okrulink().name)

        com.lagradost.cloudstream3.AcraApplication.setKey("acra_k", "acra_v")
        assertEquals("acra_v", com.lagradost.cloudstream3.AcraApplication.getKey<String>("acra_k"))
        com.lagradost.cloudstream3.AcraApplication.removeKey("acra_k")
        assertNotNull(com.lagradost.cloudstream3.AcraApplication.context)

        val listener = object : android.content.DialogInterface.OnMultiChoiceClickListener {
            override fun onClick(dialog: android.content.DialogInterface?, which: Int, isChecked: Boolean) = Unit
        }
        assertNotNull(listener)
        assertEquals("{\"a\":1}", com.google.gson.Gson().toJson(mapOf("a" to 1)))
        assertEquals(
            "https://example.com/builds/CNC%20Verse.cs3",
            DesktopRepositoryManager.resolveRelativeUrl(
                "https://example.com/builds/repo.json",
                "https://example.com/builds/CNC Verse.cs3"
            )
        )
    }

    @Test
    fun localPluginsSyntheticRepoGuardAvoidsNetworkFetch() = runTest {
        val dir = tempDir("cs-local-guard")
        val settings = AppSettings(File(dir, "prefs.properties"))
        val manager = DesktopRepositoryManager(
            settings = settings,
            reposFile = File(dir, "repos.json"),
            pluginsDir = File(dir, "plugins"),
        )
        val localUuid = kotlin.uuid.Uuid.random()
        val info = com.lagradost.cloudstream4.viewmodels.RepositoryInfo(
            iconUrl = null,
            name = "Local plugins",
            url = "https://github.com/recloudstream/cloudstream",
            description = "Locally installed plugins",
        )
        val (returnedInfo, plugins) = manager.getPlugins(info, localUuid)
        assertEquals("Local plugins", returnedInfo.name)
        assertTrue(plugins.isEmpty())
    }
}

