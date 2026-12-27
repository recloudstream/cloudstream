@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.appcompat.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import androidx.fragment.app.FragmentManager

open class AppCompatActivity : Activity() {
    private val fragmentManager = FragmentManager()
    open fun getSupportFragmentManager(): FragmentManager = fragmentManager
}

open class AlertDialog(context: Context? = null) : Dialog(context) {
    open class Builder(context: Context? = null) {
        open fun setTitle(title: CharSequence?): Builder = this
        open fun setMessage(message: CharSequence?): Builder = this
        open fun setCancelable(cancelable: Boolean): Builder = this
        open fun setPositiveButton(text: CharSequence?, listener: Any?): Builder = this
        open fun setNegativeButton(text: CharSequence?, listener: Any?): Builder = this
        open fun setNeutralButton(text: CharSequence?, listener: Any?): Builder = this
        open fun create(): AlertDialog = AlertDialog()
        open fun show(): AlertDialog = AlertDialog()
    }
}
