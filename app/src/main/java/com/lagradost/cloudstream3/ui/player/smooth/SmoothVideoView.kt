package com.lagradost.cloudstream3.ui.player.smooth

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Menerima frame dari decoder lewat SurfaceTexture, lalu menggambarnya lewat engine
 * Rust pada tiap vsync. Ukuran view diatur oleh AspectRatioFrameLayout milik pemutar.
 */
@SuppressLint("ViewConstructor")
class SmoothVideoView(
    context: Context,
    private val listener: Listener,
) : GLSurfaceView(context), GLSurfaceView.Renderer, Choreographer.FrameCallback {

    interface Listener {
        /** Surface untuk decoder; null kalau layar sedang tidak bisa menggambar. */
        fun onVideoSurface(surface: Surface?)
        fun onEngineError()
        fun onStats(stats: SmoothStats)

        /** Waktu tahan berubah; decoder perlu melepas frame sebanyak ini lebih awal. */
        fun onVideoAhead(aheadUs: Long)
    }

    /** Nilai terakhir yang dilaporkan ke [Listener.onVideoAhead] (thread utama). */
    var aheadUs = 0L
        private set

    private val pending = AtomicInteger() // frame yang antre di SurfaceTexture
    private val matrix = FloatArray(16)

    @Volatile private var arrivalNs = 0L
    @Volatile private var vsyncNs = 0L
    @Volatile private var periodNs = 16_666_667L // jarak antar vsync layar
    @Volatile private var videoW = 0
    @Volatile private var videoH = 0
    @Volatile private var config = SmoothConfig()
    @Volatile private var rebuild = false

    // hanya disentuh thread GL
    private var surfaceTexture: SurfaceTexture? = null
    private var oesTexture = 0
    private var engine = 0L
    private var screenW = 0
    private var screenH = 0
    private var hasFrame = false
    private var timestampNs = 0L
    private var dueNs = 0L          // jadwal tampil frame terbaru
    private var intervalNs = 41_708_333L
    private var extraDelayNs = 0L
    private var outputW = 0
    private var outputH = 0
    private var statsStart = 0L
    private var sourceFrames = 0
    private var shownFrames = 0
    private var skippedFrames = 0
    private var renderNsSum = 0L
    private var lagNsSum = 0L
    private var aheadNs = 0L

    // hanya disentuh thread utama
    private var videoSurface: Surface? = null
    private var windowReady = false
    private var running = false
    private var released = false
    private var lastVsyncNs = 0L
    private var lastRequestNs = 0L

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun configure(width: Int, height: Int, newConfig: SmoothConfig) {
        val old = config
        config = newConfig
        if (width == videoW && height == videoH &&
            old.maxSide == newConfig.maxSide && old.quality == newConfig.quality
        ) {
            if (old.targetFps != newConfig.targetFps) requestRefreshRate(holder)
            requestRender()
            return
        }
        videoW = width
        videoH = height
        rebuild = true
        requestRender()
    }

    /** Target fps yang benar-benar bisa dicapai layar ini. */
    fun effectiveFps(): Int {
        val refresh = display?.refreshRate?.roundToInt() ?: 60
        val wanted = config.targetFps
        return if (wanted <= 0) refresh else min(wanted, refresh)
    }

    /** Panggil setelah decoder sudah dipindahkan dari surface ini. */
    fun release() {
        released = true
        stop()
        val done = CountDownLatch(1)
        queueEvent {
            destroyEngine()
            done.countDown()
        }
        done.await(500, TimeUnit.MILLISECONDS)
        videoSurface?.release()
        videoSurface = null
        surfaceTexture?.release()
    }

    private fun destroyEngine() {
        if (engine != 0L) SmoothNative.destroy(engine)
        engine = 0L
    }

    private fun start() {
        if (running) return
        running = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val delta = frameTimeNanos - lastVsyncNs
        if (lastVsyncNs != 0L && delta in 4_000_000L..40_000_000L) periodNs = (periodNs * 7 + delta) / 8
        lastVsyncNs = frameTimeNanos
        vsyncNs = frameTimeNanos
        // Gambar hanya saat video berjalan, dan tidak lebih sering dari target
        // (layar 120Hz dengan target 60 cukup tiap dua vsync).
        val playing = pending.get() > 0 || frameTimeNanos - arrivalNs < 500_000_000L
        val target = effectiveFps().coerceAtLeast(1)
        if (playing && frameTimeNanos - lastRequestNs >= 1_000_000_000L / target - periodNs / 2) {
            lastRequestNs = frameTimeNanos
            requestRender()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        super.surfaceCreated(holder)
        windowReady = true
        requestRefreshRate(holder)
        publishSurface()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        windowReady = false
        publishSurface()
        super.surfaceDestroyed(holder)
    }

    private fun requestRefreshRate(holder: SurfaceHolder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                holder.surface.setFrameRate(
                    config.targetFps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
                )
            }
        }
    }

    private fun publishSurface() {
        if (!released) listener.onVideoSurface(videoSurface.takeIf { windowReady })
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Context baru: objek GL lama sudah hilang bersama context lama.
        destroyEngine()
        rebuild = true
        hasFrame = false
        pending.set(0)
        surfaceTexture?.release()

        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        oesTexture = id[0]
        gpuName = GLES20.glGetString(GLES20.GL_RENDERER) ?: "-"
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, oesTexture)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val texture = SurfaceTexture(oesTexture)
        texture.setOnFrameAvailableListener {
            arrivalNs = System.nanoTime()
            pending.incrementAndGet()
        }
        surfaceTexture = texture
        val surface = Surface(texture)
        post {
            videoSurface?.release()
            videoSurface = surface
            publishSurface()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = width
        screenH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val texture = surfaceTexture ?: return
        val began = System.nanoTime()
        val settings = config
        if (rebuild && videoW > 0 && videoH > 0) rebuildEngine(texture, settings)

        // Waktu konten yang harus tampil saat gambar ini muncul di layar (~2 vsync lagi).
        // Video ditahan sedikit supaya frame berikutnya sudah datang dari decoder, yang
        // melepas frame paling cepat ~40ms sebelum jadwalnya. Waktu tahan itu ditutup
        // dengan meminta decoder melepas frame lebih awal (aheadNs), jadi tetap pas dengan
        // suara. Geser sinkron dari pengguna ikut di sana, bukan dengan menumpuk antrean.
        val vsync = vsyncNs
        val lookahead = 2 * periodNs
        val hold = (lookahead + intervalNs - 40_000_000L).coerceIn(0L, 40_000_000L) + extraDelayNs
        val content = vsync + lookahead - hold

        // Frame dibiarkan antre sampai jadwalnya tiba. Kalau tertinggal, langsung dikejar,
        // jadi video tidak pernah menumpuk dan tertinggal dari suara.
        var taken = 0
        while (pending.get() > 0 && (!hasFrame || content >= dueNs)) {
            pending.decrementAndGet()
            if (acquire(texture)) taken++
        }
        if (taken > 1) skippedFrames += taken - 1

        if (!hasFrame || engine == 0L) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }
        val ahead = hold - settings.offsetMs * 1_000_000L
        if (abs(ahead - aheadNs) >= 4_000_000L) {
            aheadNs = ahead
            post {
                aheadUs = ahead / 1000
                if (!released) listener.onVideoAhead(aheadUs)
            }
        }
        val playing = vsync - arrivalNs < 2 * intervalNs
        if (playing && content > dueNs + intervalNs / 4) {
            extraDelayNs = min(extraDelayNs + 1_000_000L, 30_000_000L)
        }
        SmoothNative.render(
            engine, 0, content, 0, 0, screenW, screenH,
            1f, 0f, 0f, 1f, 0f, 0f,
            if (settings.compare) MODE_COMPARE else MODE_SMOOTH, settings.strength,
        )

        shownFrames++
        renderNsSum += System.nanoTime() - began
        // Seberapa jauh gambar tertinggal dari jadwal asli (positif = video di belakang suara).
        lagNsSum += vsync + lookahead - min(content, dueNs) - aheadNs
        if (vsync - statsStart >= 1_000_000_000L) publishStats(vsync)
    }

    private fun rebuildEngine(texture: SurfaceTexture, settings: SmoothConfig) {
        rebuild = false
        destroyEngine()
        val scale = min(1f, settings.maxSide.toFloat() / max(videoW, videoH))
        val width = max(64, (videoW * scale).roundToInt() and 1.inv())
        val height = max(64, (videoH * scale).roundToInt() and 1.inv())
        engine = SmoothNative.create(width, height, settings.quality)
        if (engine == 0L) {
            post { if (!released) listener.onEngineError() }
            return
        }
        outputW = width
        outputH = height
        // Gambar di resolusi proses; pembesaran ke layar dikerjakan hardware (jauh lebih ringan).
        post { if (!released) holder.setFixedSize(width, height) }
        if (hasFrame) push(texture) // supaya gambar tidak hilang saat video dijeda
    }

    private fun acquire(texture: SurfaceTexture): Boolean {
        texture.updateTexImage()
        var timestamp = texture.timestamp
        if (hasFrame && timestamp == timestampNs) return false // antrean sebenarnya kosong
        timestampNs = timestamp
        texture.getTransformMatrix(matrix)
        hasFrame = true
        sourceFrames++
        push(texture)
        return true
    }

    private fun push(texture: SurfaceTexture) {
        if (engine == 0L) return
        val now = System.nanoTime()
        // decoder tertentu tidak memberi jadwal tampil; pakai waktu sekarang
        val scheduled = if (abs(timestampNs - now) < 1_000_000_000L) timestampNs else now
        val due = SmoothNative.pushFrame(
            engine, oesTexture,
            matrix[0], matrix[1], matrix[4], matrix[5], matrix[12], matrix[13],
            scheduled, !isPassthrough(),
        )
        val step = due - dueNs
        if (step in 4_000_000L..200_000_000L) intervalNs = (intervalNs * 7 + step) / 8
        dueNs = due
    }

    /** Sumber sudah secepat target (mis. 60fps), jadi tidak ada frame yang perlu dibuat. */
    private fun isPassthrough(): Boolean = intervalNs * effectiveFps() < 1_100_000_000L

    private fun publishStats(now: Long) {
        val frames = shownFrames.coerceAtLeast(1)
        val stats = SmoothStats(
            sourceFps = sourceFrames,
            shownFps = shownFrames,
            targetFps = effectiveFps(),
            skipped = skippedFrames,
            renderMs = renderNsSum / frames / 1e6f,
            lagMs = lagNsSum / frames / 1e6f,
            width = outputW,
            height = outputH,
            passthrough = isPassthrough(),
        )
        extraDelayNs = max(0L, extraDelayNs - 500_000L)
        sourceFrames = 0
        shownFrames = 0
        skippedFrames = 0
        renderNsSum = 0
        lagNsSum = 0
        statsStart = now
        post { if (!released) listener.onStats(stats) }
    }

    companion object {
        private const val MODE_SMOOTH = 1
        private const val MODE_COMPARE = 2

        /** Nama GPU, diketahui setelah Smooth Motion pernah jalan. */
        @Volatile
        var gpuName = "(aktifkan Smooth Motion untuk melihat)"
            private set
    }
}
