@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop JVM compatibility shim for `CloudStreamApp` / `AcraApplication` static helpers
 * referenced by Android CloudStream `.cs3` extensions.
 */
open class CloudStreamApp {
    companion object {
        var context: Context? = androidx.appcompat.app.AppCompatActivity()

        private val kvStore = ConcurrentHashMap<String, Any?>()

        @JvmStatic
        fun <T> getKey(path: String): T? {
            @Suppress("UNCHECKED_CAST")
            return kvStore[path] as? T
        }

        @JvmStatic
        fun <T> getKey(folder: String, path: String): T? = getKey("$folder/$path")

        @JvmStatic
        fun <T> getKey(path: String, defVal: T): T = getKey<T>(path) ?: defVal

        @JvmStatic
        fun <T> getKeyClass(path: String, valueType: Class<T>): T? {
            @Suppress("UNCHECKED_CAST")
            val v = kvStore[path] ?: return null
            return if (valueType.isInstance(v)) v as T else null
        }

        @JvmStatic
        fun <T> setKey(path: String, value: T) {
            kvStore[path] = value
        }

        @JvmStatic
        fun <T> setKey(folder: String, path: String, value: T) {
            setKey("$folder/$path", value)
        }

        @JvmStatic
        fun <T> setKeyClass(path: String, value: T) {
            kvStore[path] = value
        }

        @JvmStatic
        fun removeKey(path: String) {
            kvStore.remove(path)
        }

        @JvmStatic
        fun removeKey(folder: String, path: String) {
            removeKey("$folder/$path")
        }

        @JvmStatic
        fun removeKeys(folder: String): Int {
            val prefix = "$folder/"
            val toRemove = kvStore.keys.filter { it.startsWith(prefix) }
            toRemove.forEach { kvStore.remove(it) }
            return toRemove.size
        }
    }
}

open class AcraApplication : CloudStreamApp()
