@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    fun registerVideoClickAction(element: Any?) {
        // Not used on desktop RustStream bridge
    }

    var resources: Resources? = null
    var openSettings: ((context: Context) -> Unit)? = null

    companion object {
        @JvmField
        val `$stable`: Int = 8
    }
}
