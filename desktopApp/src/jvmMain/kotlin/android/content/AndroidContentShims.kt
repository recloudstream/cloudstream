@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content

import android.content.res.Resources
import com.lagradost.cloudstream4.DesktopPaths
import java.io.File

open class Context {
    open fun getApplicationContext(): Context = this
    open fun getPackageName(): String = "com.lagradost.cloudstream3"
    open fun getCacheDir(): File = DesktopPaths.cacheDir
    open fun getFilesDir(): File = DesktopPaths.configDir
    open fun getExternalCacheDir(): File = DesktopPaths.cacheDir
    open fun getResources(): Resources = Resources()
    open fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        sharedPrefsMap.getOrPut(name ?: "default") { InMemorySharedPreferences() }
    open fun getString(resId: Int): String = ""
    open fun getString(resId: Int, vararg formatArgs: Any?): String = ""

    companion object {
        private val sharedPrefsMap = java.util.concurrent.ConcurrentHashMap<String, SharedPreferences>()
    }
}

open class ContextWrapper(base: Context? = null) : Context()

interface SharedPreferences {
    fun getString(key: String?, defValue: String?): String?
    fun getInt(key: String?, defValue: Int): Int
    fun getLong(key: String?, defValue: Long): Long
    fun getFloat(key: String?, defValue: Float): Float
    fun getBoolean(key: String?, defValue: Boolean): Boolean
    fun getStringSet(key: String?, defValues: Set<String>?): Set<String>?
    fun contains(key: String?): Boolean
    fun getAll(): Map<String, *>
    fun edit(): Editor

    interface Editor {
        fun putString(key: String?, value: String?): Editor
        fun putInt(key: String?, value: Int): Editor
        fun putLong(key: String?, value: Long): Editor
        fun putFloat(key: String?, value: Float): Editor
        fun putBoolean(key: String?, value: Boolean): Editor
        fun putStringSet(key: String?, values: Set<String>?): Editor
        fun remove(key: String?): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val data = java.util.concurrent.ConcurrentHashMap<String, Any>()

    override fun getString(key: String?, defValue: String?): String? =
        (key?.let { data[it] } as? String) ?: defValue

    override fun getInt(key: String?, defValue: Int): Int =
        (key?.let { data[it] } as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        (key?.let { data[it] } as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        (key?.let { data[it] } as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (key?.let { data[it] } as? Boolean) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? =
        (key?.let { data[it] } as? Set<String>) ?: defValues

    override fun contains(key: String?): Boolean = key != null && data.containsKey(key)

    override fun getAll(): Map<String, *> = data.toMap()

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: Set<String>?): SharedPreferences.Editor = apply { if (key != null) pending[key] = values }
        override fun remove(key: String?): SharedPreferences.Editor = apply { if (key != null) pending[key] = null }
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true; pending.clear() }
        override fun commit(): Boolean {
            if (clearAll) data.clear()
            for ((k, v) in pending) {
                if (v == null) data.remove(k) else data[k] = v
            }
            return true
        }
        override fun apply() {
            commit()
        }
    }
}

open class Intent(action: String? = null)

interface DialogInterface {
    fun cancel()
    fun dismiss()

    interface OnClickListener {
        fun onClick(dialog: DialogInterface?, which: Int)
    }

    interface OnMultiChoiceClickListener {
        fun onClick(dialog: DialogInterface?, which: Int, isChecked: Boolean)
    }

    interface OnCancelListener {
        fun onCancel(dialog: DialogInterface?)
    }

    interface OnDismissListener {
        fun onDismiss(dialog: DialogInterface?)
    }
}
