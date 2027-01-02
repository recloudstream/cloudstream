package com.lagradost.cloudstream3.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.mvvm.logError
import java.util.concurrent.ConcurrentHashMap

/**
 * An immersive activity for plugins on VR headsets. It draws nothing by itself: a plugin registers a handler,
 * and gets the activity when it is opened with [intent].
 *
 * It is an AppCompatActivity with the app theme, so plugins can open their settings (dialogs, bottom sheets) from it.
 */
class VrActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HANDLER = "vr_handler"

        private val handlers = ConcurrentHashMap<String, (VrActivity, Bundle?) -> Unit>()

        fun register(id: String, handler: (VrActivity, Bundle?) -> Unit) {
            handlers[id] = handler
        }

        fun unregister(id: String) {
            handlers.remove(id)
        }

        fun intent(context: Context, id: String): Intent =
            Intent(context, VrActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory("com.oculus.intent.category.VR")
                .putExtra(EXTRA_HANDLER, id)
    }

    /** The handler that owns this activity */
    private var handlerId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        CommonActivity.loadThemes(this)
        // Fragments of plugins can not be restored, as their classes are not in the app
        super.onCreate(null)
        val id = intent.getStringExtra(EXTRA_HANDLER)
        val handler = id?.let { handlers[it] }
        if (handler == null) {
            finish()
            return
        }
        handlerId = id
        try {
            handler(this, savedInstanceState)
        } catch (t: Throwable) {
            // A broken plugin should only close this activity, not crash the app
            logError(t)
            finish()
        }
    }

    /** There is only one VrActivity (singleTask), so a plugin opening it while it is already open ends up here */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val id = intent.getStringExtra(EXTRA_HANDLER) ?: return
        if (!handlers.containsKey(id)) return
        setIntent(intent)
        // Another plugin takes over, onCreate will call its handler
        if (id != handlerId) recreate()
    }
}
