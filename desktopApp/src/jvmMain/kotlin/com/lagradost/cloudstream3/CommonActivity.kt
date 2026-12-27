@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3

import android.app.Activity
import android.content.Context
import android.util.Log
import java.lang.ref.WeakReference

/**
 * Minimal desktop JVM compatibility shim for `com.lagradost.cloudstream3.CommonActivity`
 * so Android `.cs3` extensions that display startup toasts or inspect screen dimensions
 * can load and register their providers on desktop.
 */
object CommonActivity {
    private var _activity: WeakReference<Activity>? = null

    var activity: Activity?
        get() = _activity?.get()
        set(value) {
            _activity = value?.let { WeakReference(it) }
        }

    fun setActivityInstance(newActivity: Activity?) {
        activity = newActivity
    }

    val screenWidth: Int get() = 1920

    val screenHeight: Int get() = 1080

    val screenWidthWithOrientation: Int get() = 1920

    val screenHeightWithOrientation: Int get() = 1080

    fun showToast(message: String?, duration: Int? = null) {
        if (!message.isNullOrBlank()) {
            Log.i("CommonActivity", "Toast (desktop no-op): $message")
        }
    }

    fun showToast(message: String?) = showToast(message, null)

    fun showToast(message: Int, duration: Int? = null) {
        Log.i("CommonActivity", "Toast resId=$message (desktop no-op)")
    }

    fun showToast(act: Context?, message: String?, duration: Int? = null) = showToast(message, duration)

    fun showToast(act: Activity?, message: String?, duration: Int? = null) = showToast(message, duration)

    fun showToast(act: Activity?, message: Int, duration: Int? = null) = showToast(message, duration)
}
