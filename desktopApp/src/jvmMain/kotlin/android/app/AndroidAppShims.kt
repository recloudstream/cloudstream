@file:Suppress("unused", "UNUSED_PARAMETER")

package android.app

import android.content.Context

open class Activity : Context() {
    open fun runOnUiThread(action: Runnable?) {
        action?.run()
    }

    override fun getString(resId: Int): String = ""
}

open class Dialog(context: Context? = null) {
    open fun show() {}
    open fun dismiss() {}
    open fun cancel() {}
    open fun setCancelable(flag: Boolean) {}
    open fun isShowing(): Boolean = false
}
