@file:Suppress("unused", "UNUSED_PARAMETER")

package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.SharedPreferences
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.utils.AppUtils.parseJson

/**
 * Minimal desktop JVM compatibility shim for `com.lagradost.cloudstream3.utils.DataStore`,
 * delegating key/value storage to [CloudStreamApp] and JSON mapping to `:library`.
 */
object DataStore {
    val mapper = com.lagradost.cloudstream3.mapper

    fun getFolderName(folder: String, path: String): String = "$folder/$path"

    fun Context.getSharedPrefs(): SharedPreferences =
        getSharedPreferences("rebuild_preference", 0)

    fun Context.getDefaultSharedPrefs(): SharedPreferences =
        getSharedPreferences("default_preference", 0)

    fun Context.getKeys(folder: String): List<String> = emptyList()

    fun Context.containsKey(folder: String, path: String): Boolean =
        containsKey(getFolderName(folder, path))

    fun Context.containsKey(path: String): Boolean =
        CloudStreamApp.getKey<Any?>(path) != null

    fun Context.removeKey(folder: String, path: String) {
        CloudStreamApp.removeKey(folder, path)
    }

    fun Context.removeKey(path: String) {
        CloudStreamApp.removeKey(path)
    }

    fun Context.removeKeys(folder: String): Int =
        CloudStreamApp.removeKeys(folder)

    fun <T> Context.setKey(path: String, value: T) {
        CloudStreamApp.setKey(path, value)
    }

    fun <T> Context.setKey(folder: String, path: String, value: T) {
        CloudStreamApp.setKey(folder, path, value)
    }

    fun <T : Any> Context.getKey(path: String, valueType: Class<T>): T? {
        val existing = CloudStreamApp.getKeyClass(path, valueType)
        if (existing != null) return existing
        val raw = CloudStreamApp.getKey<String>(path) ?: return null
        return runCatching { parseJson(raw, valueType.kotlin) }.getOrNull()
    }
}
