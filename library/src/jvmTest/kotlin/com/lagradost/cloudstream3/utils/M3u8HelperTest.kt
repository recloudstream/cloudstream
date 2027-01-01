package com.lagradost.cloudstream3.utils

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class M3u8HelperTest {
    private lateinit var server: HttpServer
    private lateinit var host: String
    private val requestedPaths: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val segment = ByteArray(256) { (it or 0x80).toByte() }

    @BeforeTest
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        host = "127.0.0.1:${server.address.port}"
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            requestedPaths += path
            val body = when (path) {
                "/a/b/index.m3u8" -> playlist(key = null).encodeToByteArray()
                "/a/b/encrypted.m3u8" -> playlist(key = "/keys/k.bin").encodeToByteArray()
                "/master/separate.m3u8" -> master(separateAudio = true).encodeToByteArray()
                "/master/muxed.m3u8" -> master(separateAudio = false).encodeToByteArray()
                "/master/commentary.m3u8" -> master(separateAudio = true)
                    .replace(",URI=\"audio/ja.m3u8\"", "").encodeToByteArray()
                "/a/b/seg0.ts", "/root/seg1.ts", "/proto/seg2.ts" -> segment
                "/keys/k.bin" -> ByteArray(16)
                else -> null
            }
            val bytes = body ?: "404 not found".encodeToByteArray()
            exchange.sendResponseHeaders(if (body == null) 404 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
    }

    private fun playlist(key: String?): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-TARGETDURATION:10")
        if (key != null) appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"$key\"")
        appendLine("#EXTINF:10.0,")
        appendLine("seg0.ts")
        appendLine("#EXTINF:10.0,")
        appendLine("/root/seg1.ts")
        appendLine("#EXTINF:10.0,")
        appendLine("//$host/proto/seg2.ts")
        appendLine("#EXT-X-ENDLIST")
    }

    private fun master(separateAudio: Boolean): String = buildString {
        val audio = if (separateAudio) ",AUDIO=\"aac\"" else ""
        appendLine("#EXTM3U")
        if (separateAudio) {
            appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"Japanese\",DEFAULT=YES,LANGUAGE=\"ja\",URI=\"audio/ja.m3u8\"")
            appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"English\",DEFAULT=NO,LANGUAGE=\"en\",URI=\"audio/en.m3u8\"")
        }
        appendLine("#EXT-X-STREAM-INF:BANDWIDTH=5500000,RESOLUTION=1920x1080,CODECS=\"avc1.4d401f,mp4a.40.2\"$audio")
        appendLine("1080.m3u8")
        appendLine("#EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,CODECS=\"avc1.4d401f,mp4a.40.2\"$audio")
        appendLine("720.m3u8")
    }

    @Test
    fun generateM3u8AttachesSeparateAudioToEveryQuality() = runBlocking {
        val headers = mapOf("Origin" to "http://$host")
        val links = M3u8Helper2.generateM3u8("Test", "http://$host/master/separate.m3u8", "", headers = headers)
        assertEquals(
            listOf("1080.m3u8" to 1080, "720.m3u8" to 720, "separate.m3u8" to Qualities.Unknown.value),
            links.map { it.url.substringAfterLast("/") to it.quality },
        )
        for (link in links.take(2)) {
            assertEquals(
                listOf("http://$host/master/audio/ja.m3u8" to "ja", "http://$host/master/audio/en.m3u8" to "en"),
                link.audioTracks.map { it.url to it.lang },
            )
            assertTrue(link.audioTracks.all { it.type == ExtractorLinkType.M3U8 && it.headers == headers })

            // Extensions that copy the link without audioTracks should still get audio
            val copy = newExtractorLink("Copy", "Copy", link.url) { type = link.type }
            assertEquals(link.audioTracks, copy.audioTracks)
        }
        // The master playlist already contains the audio
        assertTrue(links.last().audioTracks.isEmpty())
    }

    @Test
    fun generateM3u8DoesNotAttachAudioWhenMuxed() = runBlocking {
        for (name in listOf("muxed", "commentary")) {
            val links = M3u8Helper2.generateM3u8("Test", "http://$host/master/$name.m3u8", "")
            assertEquals(3, links.size)
            assertTrue(links.all { it.audioTracks.isEmpty() }, name)
        }
    }

    @Test
    fun hslLazyResolvesSegmentUrlsAgainstPlaylistUrl() = runBlocking {
        val data = M3u8Helper2.hslLazy(
            M3u8Helper.M3u8Stream("http://$host/a/b/index.m3u8?token=abc"),
            requireAudio = false,
        )

        assertEquals(
            listOf(
                "http://$host/a/b/seg0.ts",
                "http://$host/root/seg1.ts",
                "http://$host/proto/seg2.ts",
            ),
            data.allTsLinks.map { it.url },
        )
        for (index in 0 until data.size) {
            assertContentEquals(segment, data.resolveLink(index))
        }
    }

    @Test
    fun hslLazyResolvesKeyUrlAgainstPlaylistUrl() = runBlocking {
        M3u8Helper2.hslLazy(
            M3u8Helper.M3u8Stream("http://$host/a/b/encrypted.m3u8"),
            requireAudio = false,
        )

        assertTrue("/keys/k.bin" in requestedPaths, "requested: $requestedPaths")
    }
}
