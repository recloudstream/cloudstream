package com.lagradost.cloudstream3.ui.player

/**
 * Pure compatibility decisions for the internal ExoPlayer.
 *
 * Kept separate from Android APIs so decoder fallback policy can be unit-tested on the JVM.
 */
internal object PlayerDeviceCompat {
    private val VIDEO_DECODER_ERROR_CODES = setOf(
        4001, // PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        4002, // PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED
        4003, // PlaybackException.ERROR_CODE_DECODING_FAILED
        4004, // PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
        4005, // PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )

    /**
     * x86/x86_64 Android devices are almost always emulators or translation layers with incomplete
     * MediaCodec implementations. ARM devices keep the normal hardware-first Auto behaviour.
     */
    fun isVirtualizedAbi(abis: Array<String>): Boolean {
        val primary = abis.firstOrNull()?.trim()?.lowercase() ?: return false
        return primary == "x86" || primary == "x86_64"
    }

    fun shouldPreferSoftwareInAuto(virtualizedDevice: Boolean, layoutSupportsSoftware: Boolean): Boolean =
        virtualizedDevice && layoutSupportsSoftware

    fun isVideoDecoderFailure(errorCode: Int, codecExceptionInCause: Boolean): Boolean {
        // Audio renderer failures are in the 5xxx range and must not reload the video decoder.
        if (errorCode in 5000..5999) return false
        return codecExceptionInCause || errorCode in VIDEO_DECODER_ERROR_CODES
    }

    fun shouldRetryVideoWithSoftwareDecoding(
        userAllowsSoftwareFallback: Boolean,
        softwareAlreadyFirst: Boolean,
        retryAttempted: Boolean,
        errorCode: Int,
        codecExceptionInCause: Boolean,
    ): Boolean =
        userAllowsSoftwareFallback &&
            !softwareAlreadyFirst &&
            !retryAttempted &&
            isVideoDecoderFailure(errorCode, codecExceptionInCause)
}
