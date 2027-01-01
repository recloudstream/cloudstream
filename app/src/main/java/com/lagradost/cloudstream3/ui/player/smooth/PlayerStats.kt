package com.lagradost.cloudstream3.ui.player.smooth

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.ui.PlayerView
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/** Mengumpulkan kejadian ExoPlayer untuk Stats for Nerds dan Diagnostik. */
@OptIn(UnstableApi::class)
class PlaybackMonitor : AnalyticsListener {
    var videoDecoder = "-"
    var audioDecoder = "-"
    var bandwidth = 0L
    var rebuffers = 0
    var underruns = 0
    private var wasReady = false

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        videoDecoder = decoderName
        DiagnosticLog.info("Decoder video $decoderName (${initializationDurationMs} ms)")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        audioDecoder = decoderName
        DiagnosticLog.info("Decoder audio $decoderName")
    }

    override fun onBandwidthEstimate(
        eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int,
        totalBytesLoaded: Long, bitrateEstimate: Long,
    ) {
        bandwidth = bitrateEstimate
    }

    override fun onDroppedVideoFrames(
        eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long,
    ) {
        DiagnosticLog.warn("Frame video hilang: $droppedFrames dalam $elapsedMs ms")
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_READY) wasReady = true
        if (state == Player.STATE_BUFFERING && wasReady) {
            rebuffers++
            DiagnosticLog.warn("Buffering di posisi ${eventTime.currentPlaybackPositionMs / 1000} s")
        }
    }

    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime, bufferSize: Int,
        bufferSizeMs: Long, elapsedSinceLastFeedMs: Long,
    ) {
        underruns++
        DiagnosticLog.warn("Audio underrun (jeda isi ${elapsedSinceLastFeedMs} ms)")
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        DiagnosticLog.error("Pemutaran ${error.errorCodeName}: ${error.message} | ${error.cause}")
    }

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
        DiagnosticLog.error("Decoder video: $videoCodecError")
    }

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) {
        DiagnosticLog.error("Decoder audio: $audioCodecError")
    }

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
        DiagnosticLog.error("Keluaran audio/sinkron: $audioSinkError")
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean,
    ) {
        if (!wasCanceled) DiagnosticLog.warn("Gagal memuat data: $error")
    }
}

/** Panel "Stats for Nerds" di atas video, diperbarui tiap detik. */
@OptIn(UnstableApi::class)
class PlayerStats(private val host: () -> PlayerView?, private val smooth: SmoothMotion) {

    /** Hanya pemutar layar penuh yang menyalakan ini. */
    var allowed = false

    private var player: ExoPlayer? = null
    private var monitor = PlaybackMonitor()
    private var panel: TextView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var lastTickMs = 0L
    private var lastCpuMs = 0L
    private var lastRendered = 0
    private var totalFrames = 0L
    private var totalSeconds = 0f
    private var ramMb = 0L
    private var freeMb = 0L
    private var ticks = 0

    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    fun setPlayer(newPlayer: ExoPlayer?) {
        if (newPlayer !== player) {
            player?.removeAnalyticsListener(monitor)
            monitor = PlaybackMonitor()
            player = newPlayer
            newPlayer?.addAnalyticsListener(monitor)
            lastRendered = 0
            totalFrames = 0
            totalSeconds = 0f
        }
        apply()
    }

    fun toggle() {
        val view = host() ?: return
        val context = view.context
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val key = context.getString(R.string.stats_for_nerds_key)
        prefs.edit { putBoolean(key, !prefs.getBoolean(key, false)) }
        apply()
    }

    fun apply() {
        val view = host() ?: return
        val context = view.context
        val show = allowed && player != null &&
                PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(context.getString(R.string.stats_for_nerds_key), false)
        if (!show) {
            hide()
            return
        }
        if (panel != null) return
        panel = createPanel(context).also {
            view.addView(
                it, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START,
                )
            )
        }
        lastTickMs = 0
        handler.post(tick)
    }

    fun release() {
        hide()
        player?.removeAnalyticsListener(monitor)
        player = null
    }

    private fun hide() {
        handler.removeCallbacks(tick)
        panel?.let { host()?.removeView(it) }
        panel = null
    }

    private fun createPanel(context: Context): TextView {
        val density = context.resources.displayMetrics.density
        return TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextColor(Color.WHITE)
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(0xB0000000.toInt())
                cornerRadius = 12 * density
            }
            translationX = 12 * density
            translationY = 48 * density
            isFocusable = false
            isClickable = false
        }
    }

    private fun update() {
        val exo = player ?: return
        val view = panel ?: return
        val context = view.context
        val now = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val seconds = if (lastTickMs == 0L) 0f else (now - lastTickMs) / 1000f
        val cpuPercent = if (seconds > 0) (cpu - lastCpuMs) / (seconds * 10) else 0f
        lastTickMs = now
        lastCpuMs = cpu

        // PSS agak mahal, cukup tiap 5 detik.
        if (ticks++ % 5 == 0) {
            ramMb = Debug.getPss() / 1024
            val info = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(info)
            freeMb = info.availMem / (1024 * 1024)
        }

        val counters = exo.videoDecoderCounters?.also { it.ensureUpdated() }
        val rendered = counters?.renderedOutputBufferCount ?: 0
        val smoothStats = smooth.stats
        val fps = smoothStats?.shownFps?.toFloat()
            ?: if (seconds > 0 && rendered >= lastRendered) (rendered - lastRendered) / seconds else 0f
        lastRendered = rendered
        if (seconds > 0 && exo.isPlaying) {
            totalFrames += (fps * seconds).toLong()
            totalSeconds += seconds
        }
        val average = if (totalSeconds > 0) totalFrames / totalSeconds else 0f
        val refresh = view.display?.refreshRate ?: 0f
        val video = exo.videoFormat
        val audio = exo.audioFormat
        val duration = exo.duration

        view.text = buildString {
            line("FPS ${f(fps)} (rata-rata ${f(average)}) · layar ${f(refresh)} Hz")
            line("Frame hilang ${counters?.droppedBufferCount ?: 0}")
            if (smoothStats != null) {
                line("Smooth ${smoothStats.sourceFps}→${smoothStats.shownFps}/${smoothStats.targetFps} fps" +
                        " ${smoothStats.width}x${smoothStats.height}" +
                        if (smoothStats.passthrough) " (sumber sudah cukup)" else "")
                line("Waktu gambar ${f(smoothStats.renderMs)} ms (CPU) · dilewati ${smoothStats.skipped}")
                line("Sinkron A/V: ${sync(smoothStats.lagMs)} (video +${smoothStats.lagMs.toInt()} ms)")
            } else {
                line("Smooth Motion: nonaktif · sinkron A/V: diatur ExoPlayer")
            }
            line("Video ${video?.width ?: 0}x${video?.height ?: 0} ${codec(video)} ${rate(video?.bitrate)}")
            line("Audio ${codec(audio)} ${audio?.sampleRate?.takeIf { it > 0 } ?: "?"} Hz " +
                    "${audio?.channelCount?.takeIf { it > 0 } ?: "?"}ch ${rate(audio?.bitrate)}")
            line("Decoder ${monitor.videoDecoder}")
            line("Decoder audio ${monitor.audioDecoder}")
            line("Jaringan ${rate(monitor.bandwidth.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())} · " +
                    "buffer ${f(exo.totalBufferedDuration / 1000f)} s")
            line("Buffering ${monitor.rebuffers}x · audio underrun ${monitor.underruns}x")
            line("Posisi ${time(exo.currentPosition)} / ${if (duration > 0) time(duration) else "live"}")
            line("CPU app ${cpuPercent.toInt()}% · RAM app $ramMb MB (bebas $freeMb MB)")
            append("GPU ${SmoothVideoView.gpuName} · pemakaian GPU tidak tersedia di Android")
        }
    }

    private fun StringBuilder.line(text: String) {
        append(text).append('\n')
    }

    private fun f(value: Float) = String.format(Locale.US, "%.1f", value)

    private fun sync(lagMs: Float) = when {
        abs(lagMs) <= 45 -> "baik"
        lagMs > 0 -> "video terlambat"
        else -> "video mendahului"
    }

    private fun codec(format: Format?): String =
        format?.codecs ?: format?.sampleMimeType?.substringAfter('/') ?: "-"

    private fun rate(bits: Int?): String =
        if (bits == null || bits <= 0) "" else "${f(bits / 1_000_000f)} Mbps"

    private fun time(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }
}
