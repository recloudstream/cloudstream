@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.utils

import android.content.Context
import com.lagradost.cloudstream3.mapper as csMapper
import java.util.concurrent.ConcurrentHashMap

object DataStore {
    val mapper = csMapper
    private val store = ConcurrentHashMap<String, Any?>()

    fun getFolderName(folder: String, path: String): String = "$folder/$path"

    fun Context.getKeys(folder: String): List<String> {
        val prefix = folder.trimEnd('/') + "/"
        return store.keys.filter { it.startsWith(prefix) }
    }

    fun Context.containsKey(folder: String, path: String): Boolean = store.containsKey(getFolderName(folder, path))
    fun Context.containsKey(path: String): Boolean = store.containsKey(path)

    fun Context.removeKey(folder: String, path: String) { store.remove(getFolderName(folder, path)) }
    fun Context.removeKey(path: String) { store.remove(path) }
    fun Context.removeKeys(folder: String): Int {
        val keys = getKeys(folder)
        keys.forEach { store.remove(it) }
        return keys.size
    }

    fun <T> Context.setKey(path: String, value: T) {
        if (value == null) store.remove(path) else store[path] = value
    }

    fun <T> Context.setKey(folder: String, path: String, value: T) {
        setKey(getFolderName(folder, path), value)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> Context.getKey(path: String, defVal: T? = null): T? = (store[path] as? T) ?: defVal

    @Suppress("UNCHECKED_CAST")
    fun <T> Context.getKey(folder: String, path: String, defVal: T? = null): T? =
        (store[getFolderName(folder, path)] as? T) ?: defVal
}
