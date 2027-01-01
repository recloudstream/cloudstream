package com.lagradost.cloudstream3.ui.player.smooth

/**
 * Jembatan ke engine interpolasi Rust (smoothcore/src/jni.rs).
 * Semua fungsi harus dipanggil dari thread OpenGL.
 */
object SmoothNative {
    /** false kalau libsmoothcore tidak ikut dibuild untuk ABI perangkat ini. */
    val available: Boolean = try {
        System.loadLibrary("smoothcore")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    external fun create(width: Int, height: Int, quality: Int): Long

    @JvmStatic
    external fun destroy(handle: Long)

    @JvmStatic
    external fun pushFrame(
        handle: Long, oesTexture: Int,
        a: Float, b: Float, c: Float, d: Float, tx: Float, ty: Float,
        dueNs: Long, estimate: Boolean,
    ): Long

    @JvmStatic
    external fun render(
        handle: Long, framebuffer: Int, contentNs: Long,
        x: Int, y: Int, width: Int, height: Int,
        a: Float, b: Float, c: Float, d: Float, tx: Float, ty: Float, mode: Int, strength: Float,
    )
}
