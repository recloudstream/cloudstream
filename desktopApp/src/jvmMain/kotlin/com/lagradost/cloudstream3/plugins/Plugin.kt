@file:Suppress("unused", "UNUSED_PARAMETER", "DEPRECATION")

package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources
import android.util.Log

/**
 * Desktop JVM compatibility shim matching Android's `com.lagradost.cloudstream3.plugins.Plugin`
 * so translated `.cs3` extensions can subclass it and register `MainAPI` / `ExtractorApi` providers.
 */
abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    var resources: Resources? = null
    var openSettings: ((context: Context) -> Unit)? = null

    fun registerVideoClickAction(element: Any?) {
        Log.i(PLUGIN_TAG, "Skipping Android-only VideoClickAction on desktop: $element")
    }
}
