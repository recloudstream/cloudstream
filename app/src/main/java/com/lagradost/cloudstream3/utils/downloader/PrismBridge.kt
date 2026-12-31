package com.lagradost.cloudstream3.utils.downloader

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getBasePath
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.CreateNotificationMetadata
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadedFileInfo
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.appendAndDontOverride
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadActionType
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadStatus
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.KEY_DOWNLOAD_INFO
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadEvent
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadProgressEvent
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadStatus
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadStatusEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface PrismProgressCallback {
    fun onProgress(downloaded: Long, total: Long, speed: Long, state: Int)
    fun onComplete(success: Boolean, path: String?, error: String?)
}

object PrismBridge {
    private const val TAG = "PrismBridge"
    private const val STATE_PAUSED = 4
    private const val STATE_COMPLETED = 5
    private const val STATE_FAILED = 6
    private const val STATE_CANCELLED = 7

    private val initialized = AtomicBoolean(false)
    private val nextJobId = AtomicLong(1L)

    val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary("prism_jni")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "libprism_jni.so not available, falling back to built-in downloader", t)
            false
        }
    }

    @JvmStatic
    external fun nativeInit(context: Context, maxConnections: Int): Boolean

    @JvmStatic
    external fun nativeStartDownload(
        jobId: Long,
        requestJson: String,
        resumePath: String,
        isMedia: Boolean,
        tryResume: Boolean,
        callback: PrismProgressCallback
    ): Boolean

    @JvmStatic
    external fun nativePause(jobId: Long): Boolean

    @JvmStatic
    external fun nativeCancel(jobId: Long, deleteFile: Boolean): Boolean

    private fun ensureInitialized(context: Context, maxConnections: Int) {
        if (initialized.compareAndSet(false, true)) {
            nativeInit(context.applicationContext, maxConnections)
        }
    }

    private fun buildRequestJson(
        link: ExtractorLink,
        tempDir: File,
        fileName: String,
        connections: Int,
        isMedia: Boolean,
        userAgent: String
    ): String {
        val headersArray = JSONArray()
        val mergedHeaders = link.headers.appendAndDontOverride(mapOf("user-agent" to userAgent))
        for ((k, v) in mergedHeaders) {
            headersArray.put(JSONArray().put(k).put(v))
        }

        val dest = JSONObject()
            .put("dir", tempDir.absolutePath)
            .put("file_name", fileName)
            .put("conflict", "overwrite")

        val root = JSONObject()
            .put("url", link.url.replace(" ", "%20"))
            .put("destination", dest)
            .put("headers", headersArray)
            .put("connections", connections.coerceIn(1, 32))

        if (link.referer.isNotBlank()) {
            root.put("referer", link.referer)
        }
        if (isMedia) {
            root.put("remux", false)
            root.put(
                "kind",
                when (link.type) {
                    ExtractorLinkType.M3U8 -> "hls"
                    ExtractorLinkType.DASH -> "dash"
                    else -> "auto"
                }
            )
        }
        return root.toString()
    }

    suspend fun downloadWithPrism(
        context: Context,
        link: ExtractorLink,
        name: String,
        folder: String,
        extension: String,
        parentId: Int,
        tryResume: Boolean,
        parallelConnections: Int,
        minimumSize: Long,
        userAgent: String,
        createNotificationCallback: (CreateNotificationMetadata) -> Unit,
    ): DownloadStatus = withContext(Dispatchers.IO) {
        if (!isAvailable) return@withContext DownloadStatus.BadConfig
        ensureInitialized(context, parallelConnections)

        val (baseFile, basePath) = context.getBasePath()
        if (baseFile == null) return@withContext DownloadStatus.BadConfig

        val isMedia = link.type == ExtractorLinkType.M3U8 || link.type == ExtractorLinkType.DASH
        val displayName = VideoDownloadManager.getDisplayName(name, extension)
        val tempDir = File(context.filesDir, "prism_downloads/$parentId")
        tempDir.mkdirs()
        val resumeFile = File(tempDir, "resume_state.json")

        val connections = maxOf(parallelConnections, 32).coerceAtMost(32)
        val requestJson = buildRequestJson(
            link = link,
            tempDir = tempDir,
            fileName = displayName,
            connections = connections,
            isMedia = isMedia,
            userAgent = userAgent
        )

        val jobId = nextJobId.getAndIncrement()
        val linkHash = link.url.hashCode()
        var resumeNext = tryResume
        var currentStatus = DownloadType.IsPending

        fun emitStatus(
            type: DownloadType,
            downloaded: Long,
            total: Long,
            speed: Long
        ) {
            currentStatus = type
            val safeTotal = if (total > 0L) total else downloaded
            createNotificationCallback(
                CreateNotificationMetadata(
                    type = type,
                    bytesDownloaded = downloaded,
                    bytesTotal = safeTotal,
                    bytesPerSecond = speed
                )
            )
            downloadStatus[parentId] = type
            downloadProgressEvent(Triple(parentId, downloaded, safeTotal))
            downloadStatusEvent(parentId to type)
        }

        val cancelRequested = AtomicBoolean(false)
        val pauseRequested = AtomicBoolean(false)

        val listener: (Pair<Int, DownloadActionType>) -> Unit = { (id, action) ->
            if (id == parentId) {
                when (action) {
                    DownloadActionType.Pause -> {
                        pauseRequested.set(true)
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            nativePause(jobId)
                        }
                    }
                    DownloadActionType.Stop -> {
                        cancelRequested.set(true)
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            nativeCancel(jobId, true)
                        }
                    }
                    DownloadActionType.Resume -> {
                        pauseRequested.set(false)
                    }
                }
            }
        }

        downloadEvent += listener
        try {
            while (isActive) {
                val doneDeferred = CompletableDeferred<Triple<Boolean, String?, String?>>()
                val callback = object : PrismProgressCallback {
                    override fun onProgress(downloaded: Long, total: Long, speed: Long, state: Int) {
                        val mapped = when (state) {
                            STATE_PAUSED -> DownloadType.IsPaused
                            STATE_COMPLETED -> DownloadType.IsDone
                            STATE_FAILED -> DownloadType.IsFailed
                            STATE_CANCELLED -> DownloadType.IsStopped
                            else -> DownloadType.IsDownloading
                        }
                        emitStatus(mapped, downloaded, total, speed)
                    }

                    override fun onComplete(success: Boolean, path: String?, error: String?) {
                        doneDeferred.complete(Triple(success, path, error))
                    }
                }

                emitStatus(DownloadType.IsPending, 0L, 0L, 0L)
                val started = nativeStartDownload(
                    jobId = jobId,
                    requestJson = requestJson,
                    resumePath = resumeFile.absolutePath,
                    isMedia = isMedia,
                    tryResume = resumeNext || resumeFile.exists(),
                    callback = callback
                )
                if (!started) {
                    return@withContext DownloadStatus.Failed(IOException("Failed to start Prism download"))
                }

                val (success, outPath, error) = doneDeferred.await()

                if (cancelRequested.get()) {
                    emitStatus(DownloadType.IsStopped, 0L, 0L, 0L)
                    tempDir.deleteRecursively()
                    return@withContext DownloadStatus.Stopped
                }

                if (pauseRequested.get()) {
                    emitStatus(DownloadType.IsPaused, 0L, 0L, 0L)
                    while (pauseRequested.get() && !cancelRequested.get() && isActive) {
                        delay(200)
                    }
                    if (cancelRequested.get()) {
                        nativeCancel(jobId, true)
                        emitStatus(DownloadType.IsStopped, 0L, 0L, 0L)
                        tempDir.deleteRecursively()
                        return@withContext DownloadStatus.Stopped
                    }
                    resumeNext = true
                    continue
                }

                if (!success || outPath == null) {
                    emitStatus(DownloadType.IsFailed, 0L, 0L, 0L)
                    return@withContext DownloadStatus.Failed(IOException(error ?: "Prism download failed"))
                }

                val srcFile = File(outPath)
                if (!srcFile.exists() || srcFile.length() < minimumSize) {
                    srcFile.delete()
                    emitStatus(DownloadType.IsFailed, 0L, 0L, 0L)
                    return@withContext DownloadStatus.InvalidInput
                }

                val finalSize = srcFile.length()
                val streamData = VideoDownloadManager.setupStream(
                    baseFile = baseFile,
                    name = name,
                    folder = folder,
                    extension = extension,
                    tryResume = false
                )
                streamData.open().use { out ->
                    srcFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                tempDir.deleteRecursively()

                setKey(
                    KEY_DOWNLOAD_INFO,
                    parentId.toString(),
                    DownloadedFileInfo(
                        totalBytes = finalSize,
                        relativePath = folder,
                        displayName = displayName,
                        basePath = basePath,
                        linkHash = linkHash
                    )
                )
                emitStatus(DownloadType.IsDone, finalSize, finalSize, 0L)
                return@withContext DownloadStatus.Success
            }
            DownloadStatus.Stopped
        } catch (t: Throwable) {
            logError(t)
            if (currentStatus != DownloadType.IsStopped) {
                emitStatus(DownloadType.IsFailed, 0L, 0L, 0L)
            }
            DownloadStatus.Failed(t)
        } finally {
            downloadEvent -= listener
            downloadStatus -= parentId
        }
    }
}
