package com.lagradost.cloudstream3.ui.player.smooth

import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer

/** Renderer video bawaan dengan dua penyesuaian yang dibutuhkan Smooth Motion. */
@OptIn(UnstableApi::class)
class SmoothSyncVideoRenderer(builder: MediaCodecVideoRenderer.Builder) : MediaCodecVideoRenderer(builder) {

    /**
     * Seberapa lebih awal (µs) frame dilepas dibanding suara, untuk menutup waktu tahan
     * Smooth Motion. Negatif = video ditunda. 0 = perilaku bawaan.
     */
    @Volatile
    var aheadUs = 0L

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
        super.render(positionUs + aheadUs, elapsedRealtimeUs)

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: MediaCodecVideoRenderer.CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat = super.getMediaFormat(
        format, codecMimeType, codecMaxValues, codecOperatingRate,
        deviceNeedsNoPostProcessWorkaround, tunnelingAudioSessionId,
    ).apply {
        // Sejak Android 10, decoder boleh membuang frame kalau permukaan belum mengambil
        // yang sebelumnya. Smooth Motion sengaja menahan frame sampai jadwalnya, jadi
        // tanpa ini sebagian frame hilang dan gerakan patah-patah.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setInteger("allow-frame-drop", 0)
    }
}
