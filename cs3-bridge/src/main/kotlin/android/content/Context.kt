@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content

import android.content.res.Resources
import java.io.File

open class Context {
    open fun getApplicationContext(): Context = this
    open fun getFilesDir(): File = File(System.getProperty("java.io.tmpdir"), "ruststream_cs3_files").apply { mkdirs() }
    open fun getCacheDir(): File = File(System.getProperty("java.io.tmpdir"), "ruststream_cs3_cache").apply { mkdirs() }
    open fun getResources(): Resources = Resources()
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = StubSharedPreferences()
    open fun getPackageName(): String = "com.ruststream.app"
}

interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun remove(key: String): Editor
        fun apply()
        fun commit(): Boolean
    }
}

private class StubSharedPreferences : SharedPreferences {
    private val map = HashMap<String, Any?>()
    override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
    override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { map[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
        override fun putInt(key: String, value: Int) = apply { map[key] = value }
        override fun putLong(key: String, value: Long) = apply { map[key] = value }
        override fun remove(key: String) = apply { map.remove(key) }
        override fun apply() {}
        override fun commit(): Boolean = true
    }
}
