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
                showToast(R.string.smooth_motion_protected, Toast.LENGTH_SHORT)
            }
            detach()
            return
        }

        val target = view ?: createView(playerView) ?: return
        target.configure(
            size.width, size.height,
            SmoothSettings.targetFps(context), SmoothSettings.maxSide(context),
        )
        val output = surface ?: return // menunggu surface OpenGL siap
        if (attachedTo !== output) {
            attachedTo = output
            announce = true
            exo.setVideoSurface(output)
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

    private fun detach() {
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
        attachedTo = null
        val original = host()?.videoSurfaceView ?: return
        original.visibility = View.VISIBLE
        val exo = player ?: return
        when (original) {
            is TextureView -> exo.setVideoTextureView(original)
            is SurfaceView -> exo.setVideoSurfaceView(original)
        }
        redrawIfPaused(exo)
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
        detach()
        showToast(R.string.smooth_motion_unsupported, Toast.LENGTH_LONG)
    }

    override fun onStats(sourceFps: Int, shownFps: Int) {
        Log.i(TAG, "stats source=$sourceFps shown=$shownFps")
        // Beri tahu sekali setelah videonya benar-benar berjalan.
        if (announce && sourceFps > 5) {
            announce = false
            val context = host()?.context ?: return
            showToast(
                context.getString(R.string.smooth_motion_stats, sourceFps, shownFps),
                Toast.LENGTH_SHORT,
            )
        }
    }

    private companion object {
        const val TAG = "SmoothMotion"
    }
}
