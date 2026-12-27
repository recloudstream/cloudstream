package com.lagradost.cloudstream3.network

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Opt-in parallel HTTP Range source for progressive VIDEO playback.
 *
 * Worker requests force HTTP/1.1 so they occupy separate TCP connections instead of being
 * multiplexed back onto one HTTP/2 connection. If the host does not honour Range, the source
 * transparently falls back to a normal sequential response.
 */
@UnstableApi
internal class ParallelRangeHttpDataSource(
    private val client: OkHttpClient,
    private val defaultHeaders: Map<String, String>,
    private val fixedHeaders: Map<String, String>,
    private val threads: Int,
    private val chunkSize: Int = ParallelPlaybackPolicy.CHUNK_BYTES,
) : BaseDataSource(true), HttpDataSource {
    private val localProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var opened = false
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var responseCode = -1
    private var responseHeaders: Map<String, List<String>> = emptyMap()
    private var resolvedUri: Uri? = null
    private var rangeSession: RangeSession? = null
    private var sequentialResponse: Response? = null
    private var sequentialCall: Call? = null
    private var sequentialStream: InputStream? = null

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        this.responseHeaders = emptyMap()
        this.responseCode = -1
        transferInitializing(dataSpec)

        val headers = LinkedHashMap<String, String>()
        headers.putAll(defaultHeaders)
        headers.putAll(fixedHeaders)
        headers.putAll(localProperties.snapshot)
        headers.putAll(dataSpec.httpRequestHeaders)

        var session: RangeSession? = null
        try {
            val newSession = RangeSession(dataSpec, headers)
            session = newSession
            val info = newSession.start()
            rangeSession = newSession
            responseCode = info.code
            responseHeaders = info.headers
            resolvedUri = Uri.parse(info.resolvedUrl)
            bytesRemaining = info.bytesRemaining
            sequentialResponse = session.sequentialResponse
            sequentialCall = session.sequentialCall
            sequentialStream = session.sequentialStream
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (oob: RangeOutOfBoundsException) {
            runCatching { session?.close() }
            runCatching { rangeSession?.close() }
            rangeSession = null
            throw HttpDataSource.HttpDataSourceException(
                oob,
                dataSpec,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        } catch (ioe: IOException) {
            runCatching { session?.close() }
            runCatching { rangeSession?.close() }
            rangeSession = null
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                ioe,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesRemaining).toInt()
        } else length

        val count = try {
            val sequential = sequentialStream
            if (sequential != null) {
                sequential.read(buffer, offset, toRead)
            } else {
                rangeSession?.read(buffer, offset, toRead) ?: C.RESULT_END_OF_INPUT
            }
        } catch (ioe: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                ioe,
                dataSpec!!,
                HttpDataSource.HttpDataSourceException.TYPE_READ,
            )
        }
        if (count < 0) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= count.toLong()
        bytesTransferred(count)
        return count
    }

    override fun close() {
        rangeSession?.close()
        rangeSession = null
        runCatching { sequentialStream?.close() }
        runCatching { sequentialResponse?.close() }
        sequentialCall?.let { runCatching { it.cancel() } }
        sequentialStream = null
        sequentialResponse = null
        sequentialCall = null
        dataSpec = null
        resolvedUri = null
        responseCode = -1
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    override fun getUri(): Uri? = resolvedUri ?: dataSpec?.uri
    override fun getResponseCode(): Int = if (opened && responseCode > 0) responseCode else -1
    override fun getResponseHeaders(): Map<String, List<String>> = responseHeaders
    override fun setRequestProperty(name: String, value: String) = localProperties.set(name, value)
    override fun clearRequestProperty(name: String) = localProperties.remove(name)
    override fun clearAllRequestProperties() = localProperties.clear()

    private data class OpenInfo(
        val code: Int,
        val headers: Map<String, List<String>>,
        val resolvedUrl: String,
        val bytesRemaining: Long,
    )

    private class RangeOutOfBoundsException(totalLength: Long) :
        IOException("Requested position beyond totalLength=$totalLength")

    private class Chunk(val index: Int, val start: Long, val expected: Int) {
        val lock = ReentrantLock()
        val cond = lock.newCondition()

        @Volatile
        var buffer: ByteArray? = null

        @Volatile
        var available: Int = 0

        @Volatile
        var completed: Boolean = false

        @Volatile
        var failed: Throwable? = null
    }

    private inner class RangeSession(
        private val spec: DataSpec,
        headers: Map<String, String>,
    ) {
        private val startPos = spec.position.coerceAtLeast(0L)
        private val requestedLength = spec.length
        private val closed = AtomicBoolean(false)
        private val sourceUrl = spec.uri.toString()
        private val requestHeaders = headers
        private val dispatcher = Dispatcher().apply {
            maxRequests = (threads * 2).coerceAtLeast(8)
            maxRequestsPerHost = threads.coerceAtLeast(4)
        }
        private val workerClient = client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(dispatcher)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        private val calls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        private val chunks = ConcurrentHashMap<Int, Chunk>()
        private val windowSlots = Semaphore((threads * 2).coerceAtLeast(2))
        private val nextIndex = AtomicInteger(0)
        private val workerCounter = AtomicInteger(0)
        private var executor: ExecutorService? = null
        private var totalChunks = 0
        private var totalLength = 0L
        private var endPos = 0L
        private var firstResponse: Response? = null
        private var firstCall: Call? = null
        private var firstUrl: String = sourceUrl
        private var position = startPos

        var sequentialResponse: Response? = null
            private set
        var sequentialCall: Call? = null
            private set
        var sequentialStream: InputStream? = null
            private set

        fun start(): OpenInfo {
            if (startPos < 0L) throw IOException("Negative position $startPos")
            val firstEnd = startPos + chunkSize - 1L
            val request = buildRequest(sourceUrl, startPos, firstEnd)
            val call = workerClient.newCall(request)
            calls.add(call)
            val response = call.execute()
            val code = response.code
            val finalUrl = response.request.url.toString()
            if (code == 206) {
                val range = ParallelPlaybackPolicy.parseContentRange(response.header("Content-Range"))
                if (range != null && range.start == startPos) {
                    totalLength = range.total
                    if (startPos >= totalLength) {
                        response.close()
                        throw RangeOutOfBoundsException(totalLength)
                    }
                    val requestedEnd = if (requestedLength > 0L) {
                        minOf(totalLength - 1L, startPos + requestedLength - 1L)
                    } else totalLength - 1L
                    endPos = requestedEnd
                    val remaining = endPos - startPos + 1L
                    if (remaining <= chunkSize.toLong()) {
                        return openSequential(response, call, code, finalUrl)
                    }
                    firstResponse = response
                    firstCall = call
                    firstUrl = finalUrl
                    val pool = Executors.newFixedThreadPool(threads) { runnable ->
                        Thread(runnable, "cs-parallel-${workerCounter.incrementAndGet()}").apply { isDaemon = true }
                    }
                    executor = pool
                    totalChunks = ((remaining + chunkSize - 1L) / chunkSize.toLong()).toInt()
                    Log.i("CS3Parallel", "Range start host=${spec.uri.host} pos=$startPos total=$totalLength threads=$threads chunk=$chunkSize chunks=$totalChunks")
                    scheduleMore()
                    return OpenInfo(code, response.headers.toMultimap(), finalUrl, remaining)
                }
                // Unknown/mismatched Content-Range: use the response as a sequential stream.
                return openSequential(response, call, code, finalUrl)
            }
            if (code == 200) {
                return openSequential(response, call, code, finalUrl)
            }
            response.close()
            calls.remove(call)
            throw IOException("HTTP $code")
        }

        private fun openSequential(response: Response, call: Call, code: Int, finalUrl: String): OpenInfo {
            val stream = response.body.byteStream()
            sequentialResponse = response
            sequentialCall = call
            sequentialStream = stream
            if (code == 200 && startPos > 0L) {
                skipFully(stream, startPos)
            }
            val contentLen = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val remaining = when {
                requestedLength > 0L -> requestedLength
                code == 200 && contentLen >= 0L -> (contentLen - startPos).coerceAtLeast(0L)
                else -> C.LENGTH_UNSET.toLong()
            }
            Log.i("CS3Parallel", "Sequential fallback host=${spec.uri.host} code=$code pos=$startPos len=$requestedLength")
            return OpenInfo(code, response.headers.toMultimap(), finalUrl, remaining)
        }

        private fun skipFully(stream: InputStream, count: Long) {
            var left = count
            val scratch = ByteArray(64 * 1024)
            while (left > 0L) {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), left).toInt())
                if (n < 0) throw IOException("EOF while skipping $left bytes")
                left -= n.toLong()
            }
        }

        private fun buildRequest(url: String, rangeStart: Long, rangeEnd: Long, range: Boolean = true): Request {
            val builder = Request.Builder().url(url).get()
            for ((name, value) in requestHeaders) builder.header(name, value)
            if (range) builder.header("Range", "bytes=$rangeStart-$rangeEnd")
            builder.header("Accept-Encoding", "identity")
            return builder.build()
        }

        private fun chunkFor(index: Int): Chunk {
            val chunkStart = startPos + index.toLong() * chunkSize.toLong()
            val chunkEnd = minOf(endPos, chunkStart + chunkSize - 1L)
            val expected = (chunkEnd - chunkStart + 1L).toInt()
            return chunks.computeIfAbsent(index) { Chunk(it, chunkStart, expected) }
        }

        private fun scheduleMore() {
            val pool = executor ?: return
            while (!closed.get()) {
                if (!windowSlots.tryAcquire()) return
                val index = nextIndex.getAndIncrement()
                if (index >= totalChunks) {
                    windowSlots.release()
                    return
                }
                try {
                    pool.execute { fetchChunk(index) }
                } catch (_: Throwable) {
                    windowSlots.release()
                    return
                }
            }
        }

        private fun fetchChunk(index: Int) {
            if (closed.get()) return
            val chunk = chunkFor(index)
            val buffer = ByteArray(chunk.expected)
            chunk.buffer = buffer
            var response: Response? = null
            var call: Call? = if (index == 0) firstCall else null
            try {
                if (index == 0) {
                    response = firstResponse
                    firstResponse = null
                    firstCall = null
                } else {
                    val rangeEnd = chunk.start + chunk.expected - 1L
                    var attempt = 0
                    while (response == null) {
                        if (closed.get()) return
                        val req = buildRequest(firstUrl, chunk.start, rangeEnd)
                        val newCall = workerClient.newCall(req)
                        call = newCall
                        calls.add(newCall)
                        val resp = try {
                            newCall.execute()
                        } catch (e: IOException) {
                            calls.remove(newCall)
                            if (attempt >= 2) throw e
                            Thread.sleep(250L * (attempt + 1))
                            attempt++
                            continue
                        }
                        if ((resp.code == 429 || resp.code == 503) && attempt < 2) {
                            calls.remove(newCall)
                            resp.close()
                            call = null
                            Thread.sleep(300L * (attempt + 1))
                            attempt++
                            continue
                        }
                        if (resp.code != 206) {
                            val code = resp.code
                            resp.close()
                            throw IOException("Chunk $index HTTP $code")
                        }
                        val range = ParallelPlaybackPolicy.parseContentRange(resp.header("Content-Range"))
                        if (range == null || range.start != chunk.start || range.end != rangeEnd) {
                            resp.close()
                            throw IOException("Invalid Content-Range for chunk $index: ${resp.header("Content-Range")}")
                        }
                        response = resp
                    }
                }
                val activeResponse = response ?: throw IOException("Missing response for chunk $index")
                val stream = activeResponse.body.byteStream()
                var readTotal = 0
                while (!closed.get() && readTotal < chunk.expected) {
                    val n = stream.read(buffer, readTotal, chunk.expected - readTotal)
                    if (n < 0) break
                    if (n > 0) {
                        readTotal += n
                        chunk.available = readTotal
                        chunk.lock.withLock { chunk.cond.signalAll() }
                    }
                }
                if (readTotal < chunk.expected) {
                    if (!closed.get()) throw IOException("Truncated range chunk $index: $readTotal/${chunk.expected}")
                    return
                }
                chunk.lock.withLock {
                    chunk.completed = true
                    chunk.cond.signalAll()
                }
            } catch (t: Throwable) {
                if (!closed.get()) {
                    chunk.lock.withLock {
                        chunk.failed = t
                        chunk.cond.signalAll()
                    }
                }
            } finally {
                runCatching { response?.close() }
                call?.let {
                    calls.remove(it)
                    if (closed.get()) runCatching { it.cancel() }
                }
            }
        }

        fun read(dest: ByteArray, destOffset: Int, maxLen: Int): Int {
            val relative = position - startPos
            val index = (relative / chunkSize.toLong()).toInt()
            val offsetInChunk = (relative % chunkSize.toLong()).toInt()
            val chunk = chunkFor(index)
            var copied = 0
            chunk.lock.withLock {
                while (!closed.get()) {
                    val available = chunk.available
                    val buffer = chunk.buffer
                    if (available > offsetInChunk && buffer != null) {
                        copied = minOf(maxLen, available - offsetInChunk)
                        System.arraycopy(buffer, offsetInChunk, dest, destOffset, copied)
                        break
                    }
                    chunk.failed?.let { throw (it as? IOException) ?: IOException(it.message ?: it.javaClass.simpleName, it) }
                    if (chunk.completed) break
                    try {
                        chunk.cond.await(250L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("Parallel stream read interrupted")
                    }
                }
            }
            if (copied <= 0) return C.RESULT_END_OF_INPUT
            position += copied.toLong()
            if (offsetInChunk + copied >= chunk.expected) {
                chunks.remove(index, chunk)
                windowSlots.release()
                scheduleMore()
            }
            return copied
        }

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            executor?.shutdownNow()
            executor = null
            runCatching { dispatcher.executorService.shutdown() }
            for (call in calls) runCatching { call.cancel() }
            calls.clear()
            for (chunk in chunks.values) {
                chunk.lock.withLock { chunk.cond.signalAll() }
            }
            chunks.clear()
            runCatching { firstResponse?.close() }
            firstResponse = null
            runCatching { sequentialStream?.close() }
            runCatching { sequentialResponse?.close() }
            sequentialCall?.let { runCatching { it.cancel() } }
            sequentialStream = null
            sequentialResponse = null
            sequentialCall = null
        }
    }

    class Factory(
        private val client: OkHttpClient,
        private val headers: Map<String, String>,
        private val threads: Int,
        private val chunkSize: Int = ParallelPlaybackPolicy.CHUNK_BYTES,
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        override fun setDefaultRequestProperties(defaultRequestProperties: MutableMap<String, String>): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }

        override fun createDataSource(): HttpDataSource = ParallelRangeHttpDataSource(
            client = client,
            defaultHeaders = defaultRequestProperties.snapshot,
            fixedHeaders = headers,
            threads = threads,
            chunkSize = chunkSize,
        )
    }

}
