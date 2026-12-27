package com.lagradost.cloudstream4.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object DesktopStorage {
    val json: Json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
        coerceInputValues = true
    }

    fun stripBom(raw: String): String = raw.removePrefix("\uFEFF").trim()

    inline fun <reified T> decodeJson(raw: String): T =
        json.decodeFromString(stripBom(raw))

    inline fun <reified T> readJson(file: File, default: T): T {
        if (!file.exists() || file.length() == 0L) return default
        return runCatching {
            decodeJson<T>(file.readText(Charsets.UTF_8))
        }.getOrDefault(default)
    }

    inline fun <reified T> writeJsonAtomic(file: File, value: T) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val temp = File(parent ?: file.absoluteFile.parentFile, "${file.name}.tmp")
        temp.writeText(json.encodeToString(value), Charsets.UTF_8)
        try {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}
