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
    open fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = SharedPreferences()
    open fun getString(resId: Int): String = ""
    open fun getString(resId: Int, vararg formatArgs: Any?): String = ""
}

open class ContextWrapper(base: Context? = null) : Context()

open class SharedPreferences {
    open fun getString(key: String?, defValue: String?): String? = defValue
    open fun getInt(key: String?, defValue: Int): Int = defValue
    open fun getLong(key: String?, defValue: Long): Long = defValue
    open fun getFloat(key: String?, defValue: Float): Float = defValue
    open fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
    open fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? = defValues
    open fun contains(key: String?): Boolean = false
    open fun getAll(): Map<String, *> = emptyMap<String, Any>()
    open fun edit(): Editor = Editor()

    open class Editor {
        open fun putString(key: String?, value: String?): Editor = this
        open fun putInt(key: String?, value: Int): Editor = this
        open fun putLong(key: String?, value: Long): Editor = this
        open fun putFloat(key: String?, value: Float): Editor = this
        open fun putBoolean(key: String?, value: Boolean): Editor = this
        open fun putStringSet(key: String?, values: Set<String>?): Editor = this
        open fun remove(key: String?): Editor = this
        open fun clear(): Editor = this
        open fun commit(): Boolean = true
        open fun apply() = Unit
    }
}

open class Intent(action: String? = null)
