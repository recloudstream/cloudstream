package com.lagradost.cloudstream3

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.downloader.PrismBridge
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class PrismMultiDownloadTest {

    @Test
    fun prismEngineLoadsAndHandlesMultipleConcurrentDownloads() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Log.i("PrismTest", "Step 1: checking PrismBridge.isAvailable")
        assertTrue("libprism_jni.so should be available", PrismBridge.isAvailable)
        Log.i("PrismTest", "Step 2: PrismBridge.isAvailable = true")

        val payload = ByteArray(256 * 1024) { (it % 251).toByte() }
        val server = ServerSocket(0)
        val port = server.localPort

        val running = AtomicBoolean(true)
        val serverThread = thread(isDaemon = true) {
            while (running.get()) {
                try {
                    val sock = server.accept()
                    thread(isDaemon = true) {
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader()
                            var line = reader.readLine()
                            var rangeHeader: String? = null
                            while (!line.isNullOrEmpty()) {
                                if (line.startsWith("Range:", ignoreCase = true)) {
                                    rangeHeader = line.substringAfter(":").trim()
                                }
                                line = reader.readLine()
                            }
                            var start = 0
                            var end = payload.size - 1
                            var isPartial = false
                            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                                val parts = rangeHeader.removePrefix("bytes=").split("-")
                                start = (parts[0].toIntOrNull() ?: 0).coerceIn(0, payload.size - 1)
                                end = (parts.getOrNull(1)?.toIntOrNull() ?: (payload.size - 1)).coerceAtMost(payload.size - 1)
                                isPartial = true
                            }
                            val len = (end - start + 1).coerceAtLeast(0)
                            val out = s.getOutputStream()
                            val status = if (isPartial) "206 Partial Content" else "200 OK"
                            val headers = buildString {
                                append("HTTP/1.1 $status\r\n")
                                append("Content-Length: $len\r\n")
                                append("Accept-Ranges: bytes\r\n")
                                if (isPartial) {
                                    append("Content-Range: bytes $start-$end/${payload.size}\r\n")
                                }
                                append("Connection: close\r\n\r\n")
                            }
                            out.write(headers.toByteArray())
                            if (len > 0) {
                                out.write(payload, start, len)
                            }
                            out.flush()
                        }
                    }
                } catch (_: Throwable) {
                    break
                }
            }
        }

        try {
            Log.i("PrismTest", "Step 3: starting 4 concurrent Prism downloads on port $port")
            val jobs = (1..4).map { idx ->
                async {
                    val link = ExtractorLink(
                        source = "TestSource",
                        name = "Test$idx",
                        url = "http://127.0.0.1:$port/video_$idx.mp4",
                        referer = "",
                        quality = 1080,
                        type = ExtractorLinkType.VIDEO
                    )
                    PrismBridge.downloadWithPrism(
                        context = context,
                        link = link,
                        name = "prism_test_$idx",
                        folder = "PrismTest",
                        extension = "mp4",
                        parentId = 99000 + idx,
                        tryResume = false,
                        parallelConnections = 3,
                        minimumSize = 1024L,
                        userAgent = "CloudstreamTest/1.0",
                        createNotificationCallback = {}
                    )
                }
            }

            val results = jobs.awaitAll()
            results.forEachIndexed { i, res ->
                assertTrue("Download ${i + 1} failed: $res", res is VideoDownloadManager.DownloadStatus.Success)
            }
        } finally {
            running.set(false)
            server.close()
            serverThread.interrupt()
        }
    }
}
