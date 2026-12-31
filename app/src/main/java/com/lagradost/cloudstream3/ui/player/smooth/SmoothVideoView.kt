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
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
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
        fun onStats(sourceFps: Int, shownFps: Int)
    }

    private val frameAvailable = AtomicBoolean()
    private val matrix = FloatArray(16)

    @Volatile private var arrivalNs = 0L
    @Volatile private var vsyncNs = 0L
    @Volatile private var videoW = 0
    @Volatile private var videoH = 0
    @Volatile private var maxSide = 1280
    @Volatile private var targetFps = 60
    @Volatile private var rebuild = false

    // hanya disentuh thread GL
    private var surfaceTexture: SurfaceTexture? = null
    private var oesTexture = 0
    private var engine = 0L
    private var screenW = 0
    private var screenH = 0
    private var hasFrame = false
    private var lastDrawVsync = 0L
    private var statsStart = 0L
    private var sourceFrames = 0
    private var shownFrames = 0

    // hanya disentuh thread utama
    private var videoSurface: Surface? = null
    private var windowReady = false
    private var running = false
    private var released = false

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun configure(width: Int, height: Int, fps: Int, side: Int) {
        targetFps = fps
        if (width == videoW && height == videoH && side == maxSide) return
        videoW = width
        videoH = height
        maxSide = side
        rebuild = true
        requestRender()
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
        vsyncNs = frameTimeNanos
        // Saat video dijeda tidak ada frame baru, jadi tidak perlu menggambar terus.
        if (frameTimeNanos - arrivalNs < 500_000_000L) requestRender()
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
                    targetFps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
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
        surfaceTexture?.release()

        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        oesTexture = id[0]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, oesTexture)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val texture = SurfaceTexture(oesTexture)
        texture.setOnFrameAvailableListener {
            arrivalNs = System.nanoTime()
            frameAvailable.set(true)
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
        var repush = false
        if (rebuild && videoW > 0 && videoH > 0) {
            rebuild = false
            destroyEngine()
            val scale = min(1f, maxSide.toFloat() / max(videoW, videoH))
            val width = max(64, (videoW * scale).roundToInt() and 1.inv())
            val height = max(64, (videoH * scale).roundToInt() and 1.inv())
            texture.setDefaultBufferSize(width, height)
            engine = SmoothNative.create(width, height)
            if (engine == 0L) post { if (!released) listener.onEngineError() }
            repush = hasFrame // supaya gambar tidak hilang saat video dijeda
        }

        val fresh = frameAvailable.getAndSet(false)
        if (fresh) {
            texture.updateTexImage()
            texture.getTransformMatrix(matrix)
            hasFrame = true
            sourceFrames++
        }
        if ((fresh || repush) && engine != 0L) {
            SmoothNative.pushFrame(
                engine, oesTexture,
                matrix[0], matrix[1], matrix[4], matrix[5], matrix[12], matrix[13],
                texture.timestamp, arrivalNs, true,
            )
        }

        if (!hasFrame || engine == 0L) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }

        // Kalau layar lebih cepat dari target (mis. layar 120Hz, target 60), tahan waktunya.
        val now = vsyncNs
        if (now - lastDrawVsync >= 1_000_000_000L / targetFps - 2_000_000L) {
            lastDrawVsync = now
            shownFrames++
        }
        SmoothNative.render(
            engine, 0, lastDrawVsync, 0, 0, screenW, screenH,
            1f, 0f, 0f, 1f, 0f, 0f, MODE_SMOOTH,
        )

        if (now - statsStart >= 1_000_000_000L) {
            val source = sourceFrames
            val shown = shownFrames
            sourceFrames = 0
            shownFrames = 0
            statsStart = now
            post { if (!released) listener.onStats(source, shown) }
        }
    }

    private companion object {
        const val MODE_SMOOTH = 1
    }
}
