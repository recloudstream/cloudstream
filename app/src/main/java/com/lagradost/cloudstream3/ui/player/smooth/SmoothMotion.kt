package com.lagradost.cloudstream3.ui.player.smooth

import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R

/**
 * Mengalihkan keluaran video ExoPlayer ke [SmoothVideoView] saat Smooth Motion aktif,
 * dan mengembalikannya ke surface asli PlayerView saat tidak bisa dipakai.
 */
@OptIn(UnstableApi::class)
class SmoothMotion(private val host: () -> PlayerView?) : SmoothVideoView.Listener {

    /** Hanya pemutar layar penuh yang menyalakan ini; trailer tetap biasa. */
    var allowed = false

    private var player: ExoPlayer? = null
    private var view: SmoothVideoView? = null
    private var frame: ViewGroup? = null
    private var surface: Surface? = null
    private var attachedTo: Surface? = null // surface kita yang sedang dipakai decoder
    private var failed = false
    private var announce = false
    private var warnedProtected = false
    private var slowSeconds = 0
    private var downgrade = 0 // penurunan otomatis pada mode Auto

    /** Angka terakhir dari renderer; null kalau Smooth Motion tidak sedang dipakai. */
    var stats: SmoothStats? = null
        private set

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) = apply()
        override fun onTracksChanged(tracks: Tracks) = apply()
        override fun onRenderedFirstFrame() = apply()
    }

    /** Ikuti zoom / geser yang diterapkan pemutar ke surface aslinya. */
    private val mirrorTransform = ViewTreeObserver.OnPreDrawListener {
        val source = host()?.videoSurfaceView
        val target = view
        if (source != null && target != null) {
            if (target.scaleX != source.scaleX) target.scaleX = source.scaleX
            if (target.scaleY != source.scaleY) target.scaleY = source.scaleY
            if (target.translationX != source.translationX) target.translationX = source.translationX
            if (target.translationY != source.translationY) target.translationY = source.translationY
        }
        true
    }

    fun setPlayer(newPlayer: ExoPlayer?) {
        if (newPlayer !== player) {
            player?.removeListener(playerListener)
            // PlayerView sudah memasang surface aslinya ke pemutar baru.
            attachedTo = null
            host()?.videoSurfaceView?.visibility = View.VISIBLE
            player = newPlayer
            warnedProtected = false
            slowSeconds = 0
            downgrade = 0
            stats = null
            newPlayer?.addListener(playerListener)
        }
        apply()
    }

    /** Terapkan keadaan sekarang; aman dipanggil berkali-kali. */
    fun apply() {
        val playerView = host() ?: return
        val exo = player ?: return
        val context = playerView.context
        if (!allowed || failed || !SmoothSettings.isEnabled(context) ||
            !SmoothSettings.isSupported(context)
        ) {
            detach()
            return
        }
        val size = exo.videoSize
        if (size.width <= 0 || size.height <= 0) return
        if (isProtectedOrHdr(exo)) {
            if (!warnedProtected) {
                warnedProtected = true
                DiagnosticLog.warn("Smooth Motion dilewati: video DRM atau HDR")
                showToast(R.string.smooth_motion_protected, Toast.LENGTH_SHORT)
            }
            detach()
            return
        }

        val target = view ?: createView(playerView) ?: return
        target.configure(size.width, size.height, adapted(SmoothSettings.load(context)))
        val output = surface ?: return // menunggu surface OpenGL siap
        if (attachedTo !== output) {
            attachedTo = output
            announce = true
            exo.setVideoSurface(output)
            setVideoAhead(target.aheadUs)
            DiagnosticLog.info("Smooth Motion aktif: ${size.width}x${size.height}, ${SmoothSettings.load(context)}")
            playerView.videoSurfaceView?.visibility = View.INVISIBLE
            redrawIfPaused(exo)
        }
    }

    fun release() {
        detach()
        player?.removeListener(playerListener)
        player = null
    }

    private fun createView(playerView: PlayerView): SmoothVideoView? {
        val content = playerView.findViewById<AspectRatioFrameLayout>(
            androidx.media3.ui.R.id.exo_content_frame
        ) ?: return null
        val created = SmoothVideoView(content.context, this)
        // Indeks 0: subtitle, shutter, dan tombol tetap berada di atas video.
        content.addView(
            created, 0, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        content.viewTreeObserver.addOnPreDrawListener(mirrorTransform)
        frame = content
        view = created
        return created
    }

    private fun adapted(config: SmoothConfig): SmoothConfig {
        if (!config.adaptive || downgrade == 0) return config
        return config.copy(quality = 0, maxSide = if (downgrade == 1) 1280 else if (downgrade == 2) 960 else 640)
    }

    private fun detach() {
        stats = null
        val old = view ?: return
        if (attachedTo != null) restoreOutput()
        view = null
        surface = null
        frame?.viewTreeObserver?.removeOnPreDrawListener(mirrorTransform)
        old.release()
        frame?.removeView(old)
        frame = null
    }

    private fun restoreOutput() {
        DiagnosticLog.info("Smooth Motion dilepas, kembali ke pemutar biasa")
        attachedTo = null
        setVideoAhead(0)
        val original = host()?.videoSurfaceView ?: return
        original.visibility = View.VISIBLE
        val exo = player ?: return
        when (original) {
            is TextureView -> exo.setVideoTextureView(original)
            is SurfaceView -> exo.setVideoSurfaceView(original)
        }
        redrawIfPaused(exo)
    }

    /** Kompensasi waktu tahan: hanya renderer decoder hardware yang mendukungnya. */
    private fun setVideoAhead(aheadUs: Long) {
        val exo = player ?: return
        for (index in 0 until exo.rendererCount) {
            (exo.getRenderer(index) as? SmoothSyncVideoRenderer)?.aheadUs = aheadUs
        }
    }

    /** Setelah surface diganti saat dijeda, minta decoder menggambar ulang frame ini. */
    private fun redrawIfPaused(exo: ExoPlayer) {
        if (exo.playbackState == Player.STATE_READY && !exo.playWhenReady) {
            exo.seekTo(exo.currentPosition)
        }
    }

    /** DRM butuh surface aman, dan HDR akan pucat kalau lewat shader SDR. */
    private fun isProtectedOrHdr(exo: ExoPlayer): Boolean {
        val selected = exo.currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group ->
                (0 until group.length).filter { group.isTrackSelected(it) }
                    .map { group.getTrackFormat(it) }
            }
        return (selected + listOfNotNull(exo.videoFormat)).any {
            it.drmInitData != null || it.cryptoType != C.CRYPTO_TYPE_NONE ||
                    ColorInfo.isTransferHdr(it.colorInfo)
        }
    }

    override fun onVideoSurface(surface: Surface?) {
        this.surface = surface
        if (surface == null) {
            if (attachedTo != null) restoreOutput()
        } else {
            apply()
        }
    }

    override fun onEngineError() {
        failed = true
        DiagnosticLog.error("Engine Smooth Motion gagal dibuat di perangkat ini")
        detach()
        showToast(R.string.smooth_motion_unsupported, Toast.LENGTH_LONG)
    }

    override fun onVideoAhead(aheadUs: Long) {
        if (attachedTo != null) setVideoAhead(aheadUs)
    }

    override fun onStats(stats: SmoothStats) {
        this.stats = stats
        Log.i(
            TAG, "stats source=${stats.sourceFps} shown=${stats.shownFps} skip=${stats.skipped} " +
                    "lag=${"%.0f".format(stats.lagMs)}ms render=${"%.1f".format(stats.renderMs)}ms " +
                    "${stats.width}x${stats.height}"
        )
        adapt(stats)
        // Beri tahu sekali setelah videonya benar-benar berjalan.
        if (announce && stats.sourceFps > 5) {
            announce = false
            val context = host()?.context ?: return
            showToast(
                context.getString(R.string.smooth_motion_stats, stats.sourceFps, stats.shownFps),
                Toast.LENGTH_SHORT,
            )
        }
    }

    /** Mode Auto: kalau tiga detik berturut-turut tidak terkejar, turunkan beban. */
    private fun adapt(stats: SmoothStats) {
        val context = host()?.context ?: return
        val playing = stats.sourceFps > 5
        val slow = playing && (stats.shownFps < stats.targetFps * 0.8f ||
                stats.skipped > stats.sourceFps / 8)
        slowSeconds = if (slow) slowSeconds + 1 else 0
        if (slowSeconds < 3 || downgrade >= 3 || !SmoothSettings.load(context).adaptive) return
        slowSeconds = 0
        downgrade++
        DiagnosticLog.warn("Smooth Motion kewalahan (${stats.shownFps}/${stats.targetFps} fps), beban diturunkan ke tingkat $downgrade")
        apply()
    }

    private companion object {
        const val TAG = "SmoothMotion"
    }
}
