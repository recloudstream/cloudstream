@file:Suppress("unused", "UNUSED_PARAMETER")

package android.os

object Build {
    @JvmField val MANUFACTURER: String = "Desktop"
    @JvmField val MODEL: String = System.getProperty("os.name").orEmpty().ifBlank { "JVM" }
    @JvmField val BRAND: String = "CloudStream"
    @JvmField val DEVICE: String = "desktop"
    @JvmField val PRODUCT: String = "CloudStreamDesktop"

    object VERSION {
        @JvmField val SDK_INT: Int = 34
        @JvmField val RELEASE: String = "14"
    }
}

open class Looper {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper = main
    }
}

open class Handler(looper: Looper? = null) {
    constructor() : this(Looper.getMainLooper())
    open fun post(r: Runnable): Boolean {
        r.run()
        return true
    }
    open fun postDelayed(r: Runnable, delayMillis: Long): Boolean = post(r)
    open fun removeCallbacks(r: Runnable) = Unit
}
