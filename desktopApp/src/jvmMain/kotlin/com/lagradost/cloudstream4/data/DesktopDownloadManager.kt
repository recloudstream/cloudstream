package com.lagradost.cloudstream4.data

import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream4.AppSettings
import com.lagradost.cloudstream4.DesktopPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DesktopDownloadManager(
    private val settings: AppSettings,
    private val downloadsFile: File = DesktopPaths.downloadsFile,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val lock = Any()

    private val _tasks = MutableStateFlow(loadInitialTasks())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private fun loadInitialTasks(): List<DownloadTask> {
        return DesktopStorage.readJson<List<DownloadTask>>(downloadsFile, emptyList()).map { task ->
            // Downloads interrupted by app exit become Cancelled so users can retry cleanly
            if (task.status == DownloadStatus.Downloading || task.status == DownloadStatus.Queued) {
                task.copy(status = DownloadStatus.Cancelled, speedBytesPerSec = 0L)
            } else task
        }
    }

    private fun persist(list: List<DownloadTask>) {
        runCatching { DesktopStorage.writeJsonAtomic(downloadsFile, list) }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        synchronized(lock) {
            val next = _tasks.value.map { if (it.id == id) transform(it) else it }
            _tasks.value = next
            persist(next)
        }
    }

    fun enqueue(
        title: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        preferredFileName: String? = null,
    ): DownloadTask {
        val dir = DesktopPaths.resolveDownloadsDir(settings.general.downloadPath.get())
        val isHls = isHlsUrl(url)
        val ext = guessExtension(url, isHls)
        val baseName = sanitizeFileName(preferredFileName ?: title)
        val outputFile = uniqueFile(dir, baseName, ext)

        val task = DownloadTask(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { baseName },
            url = url.trim(),
            outputPath = outputFile.absolutePath,
            headers = headers,
            isHls = isHls,
            status = DownloadStatus.Queued,
        )

        synchronized(lock) {
            val next = listOf(task) + _tasks.value
            _tasks.value = next
            persist(next)
        }

        startJob(task)
        return task
    }

    fun retry(id: String) {
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.status == DownloadStatus.Downloading) return
        val reset = task.copy(
            status = DownloadStatus.Queued,
            bytesDownloaded = 0L,
            speedBytesPerSec = 0L,
            completedSegments = 0,
            errorMessage = null,
            updatedAtMs = System.currentTimeMillis(),
        )
        updateTask(id) { reset }
        startJob(reset)
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        updateTask(id) {
            it.copy(
                status = DownloadStatus.Cancelled,
                speedBytesPerSec = 0L,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun remove(id: String, deleteFile: Boolean = false) {
        jobs.remove(id)?.cancel()
        val existing = _tasks.value.firstOrNull { it.id == id }
        if (deleteFile && existing != null) {
            runCatching { File(existing.outputPath).delete() }
        }
        synchronized(lock) {
            val next = _tasks.value.filterNot { it.id == id }
            _tasks.value = next
            persist(next)
        }
    }

    fun clearCompleted() {
        synchronized(lock) {
            val next = _tasks.value.filterNot { it.status == DownloadStatus.Completed }
            _tasks.value = next
            persist(next)
        }
    }

    private fun startJob(task: DownloadTask) {
        val maxParallel = settings.general.parallelDownloads.get().coerceIn(1, 6)
        val semaphore = Semaphore(maxParallel)
        val job = scope.launch {
            semaphore.withPermit {
                updateTask(task.id) {
                    it.copy(status = DownloadStatus.Downloading, errorMessage = null, updatedAtMs = System.currentTimeMillis())
                }
                try {
                    if (task.isHls) {
                        downloadHls(task)
                    } else {
                        downloadDirect(task)
                    }
                    updateTask(task.id) {
                        it.copy(
                            status = DownloadStatus.Completed,
                            speedBytesPerSec = 0L,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                } catch (_: CancellationException) {
                    updateTask(task.id) {
                        it.copy(
                            status = DownloadStatus.Cancelled,
                            speedBytesPerSec = 0L,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                } catch (t: Throwable) {
                    updateTask(task.id) {
                        it.copy(
                            status = DownloadStatus.Failed,
                            speedBytesPerSec = 0L,
                            errorMessage = t.message ?: t::class.simpleName ?: "Download failed",
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                } finally {
                    jobs.remove(task.id)
                }
            }
        }
        jobs[task.id] = job
    }

    private suspend fun downloadDirect(task: DownloadTask) {
        val outputFile = File(task.outputPath)
        outputFile.parentFile?.mkdirs()
        val response = app.get(task.url, headers = task.headers).okhttpResponse
        if (!response.isSuccessful) {
            throw IllegalStateException("HTTP ${response.code} ${response.message}")
        }
        val body = response.body
        val total = body.contentLength().takeIf { it > 0L }
        var downloaded = 0L
        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = 0L

        body.byteStream().use { input ->
            outputFile.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastEmitMs >= 300L) {
                        val deltaBytes = downloaded - lastBytes
                        val deltaSec = (now - lastEmitMs) / 1000.0
                        val speed = if (deltaSec > 0) (deltaBytes / deltaSec).toLong() else 0L
                        lastEmitMs = now
                        lastBytes = downloaded
                        updateTask(task.id) {
                            it.copy(
                                bytesDownloaded = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                updatedAtMs = now,
                            )
                        }
                    }
                }
            }
        }
        updateTask(task.id) {
            it.copy(bytesDownloaded = downloaded, totalBytes = total ?: downloaded, speedBytesPerSec = 0L)
        }
    }

    private suspend fun downloadHls(task: DownloadTask) {
        val outputFile = File(task.outputPath)
        outputFile.parentFile?.mkdirs()
        var playlistUrl = task.url
        var playlistText = app.get(playlistUrl, headers = task.headers).text

        // If master playlist, pick the highest-bandwidth variant stream
        val variantUrl = pickBestHlsVariant(playlistUrl, playlistText)
        if (variantUrl != null) {
            playlistUrl = variantUrl
            playlistText = app.get(playlistUrl, headers = task.headers).text
        }

        val segments = parseHlsSegments(playlistUrl, playlistText)
        require(segments.isNotEmpty()) { "HLS playlist contained no downloadable segments." }

        var totalBytes = 0L
        var lastEmitMs = System.currentTimeMillis()
        var lastBytes = 0L

        outputFile.outputStream().use { output ->
            segments.forEachIndexed { index, segmentUrl ->
                val resp = app.get(segmentUrl, headers = task.headers).okhttpResponse
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Segment ${index + 1} HTTP ${resp.code}")
                }
                resp.body.byteStream().use { segIn ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = segIn.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        totalBytes += read
                    }
                }
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 250L || index == segments.lastIndex) {
                    val deltaSec = ((now - lastEmitMs).coerceAtLeast(1L)) / 1000.0
                    val speed = ((totalBytes - lastBytes) / deltaSec).toLong().coerceAtLeast(0L)
                    lastEmitMs = now
                    lastBytes = totalBytes
                    updateTask(task.id) {
                        it.copy(
                            bytesDownloaded = totalBytes,
                            completedSegments = index + 1,
                            totalSegments = segments.size,
                            speedBytesPerSec = speed,
                            updatedAtMs = now,
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun isHlsUrl(url: String): Boolean {
            val clean = url.substringBefore('?').substringBefore('#').lowercase()
            return clean.endsWith(".m3u8") || clean.endsWith(".m3u")
        }

        fun guessExtension(url: String, isHls: Boolean): String {
            if (isHls) return "ts"
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            return when {
                path.endsWith(".mp4") -> "mp4"
                path.endsWith(".mkv") -> "mkv"
                path.endsWith(".webm") -> "webm"
                path.endsWith(".avi") -> "avi"
                path.endsWith(".mov") -> "mov"
                path.endsWith(".mp3") -> "mp3"
                path.endsWith(".m4a") -> "m4a"
                else -> "mp4"
            }
        }

        fun sanitizeFileName(raw: String): String {
            return raw
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trimEnd('.')
                .take(120)
                .ifBlank { "cloudstream_download" }
        }

        private fun uniqueFile(dir: File, baseName: String, ext: String): File {
            var candidate = File(dir, "$baseName.$ext")
            var index = 1
            while (candidate.exists()) {
                candidate = File(dir, "$baseName ($index).$ext")
                index++
            }
            return candidate
        }

        fun pickBestHlsVariant(baseUrl: String, playlist: String): String? {
            if (!playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return null
            val lines = playlist.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            var bestBw = -1L
            var bestUrl: String? = null
            val bwRegex = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)

            for (i in lines.indices) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val bw = bwRegex.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val next = lines.getOrNull(i + 1) ?: continue
                    if (!next.startsWith("#") && bw >= bestBw) {
                        bestBw = bw
                        bestUrl = resolveRelativeUrl(baseUrl, next)
                    }
                }
            }
            return bestUrl
        }

        fun parseHlsSegments(baseUrl: String, playlist: String): List<String> =
            playlist.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { resolveRelativeUrl(baseUrl, it) }
                .toList()

        fun resolveRelativeUrl(baseUrl: String, relative: String): String {
            if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) {
                return relative
            }
            return runCatching {
                URI(baseUrl).resolve(relative).toString()
            }.getOrDefault(relative)
        }

        fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return "%.1f KB".format(kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return "%.1f MB".format(mb)
            val gb = mb / 1024.0
            return "%.2f GB".format(gb)
        }

        fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"
    }
}
