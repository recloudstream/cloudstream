package com.lagradost.cloudstream4.data

import java.io.File
import java.util.zip.ZipFile

/**
 * Inspects a downloaded `.cs3` or `.jar` plugin archive to determine whether it contains
 * JVM `.class` bytecode loadable on desktop or Android-only Dalvik `classes.dex` bytecode.
 */
object PluginArchiveInspector {

    fun inspect(file: File): PluginArchiveInfo {
        if (!file.exists() || !file.isFile) {
            return PluginArchiveInfo(
                filePath = file.absolutePath,
                compatibility = PluginCompatibility.InvalidArchive,
                manifest = null,
                classEntryCount = 0,
                dexEntryCount = 0,
                errorMessage = "File does not exist",
            )
        }

        return runCatching {
            ZipFile(file).use { zip ->
                var classCount = 0
                var dexCount = 0
                var manifest: PluginManifestJson? = null

                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    when {
                        name.endsWith(".class", ignoreCase = true) -> classCount++
                        name.endsWith(".dex", ignoreCase = true) -> dexCount++
                        name.equals("manifest.json", ignoreCase = true) -> {
                            val content = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                            manifest = runCatching {
                                DesktopStorage.json.decodeFromString<PluginManifestJson>(content)
                            }.getOrNull()
                        }
                    }
                }

                val compatibility = when {
                    classCount > 0 -> PluginCompatibility.JvmCompatible
                    dexCount > 0 -> PluginCompatibility.AndroidDexOnly
                    else -> PluginCompatibility.InvalidArchive
                }

                PluginArchiveInfo(
                    filePath = file.absolutePath,
                    compatibility = compatibility,
                    manifest = manifest,
                    classEntryCount = classCount,
                    dexEntryCount = dexCount,
                    errorMessage = if (compatibility == PluginCompatibility.InvalidArchive) {
                        "Archive contains no JVM .class or Android .dex bytecode"
                    } else null,
                )
            }
        }.getOrElse { ex ->
            PluginArchiveInfo(
                filePath = file.absolutePath,
                compatibility = PluginCompatibility.InvalidArchive,
                manifest = null,
                classEntryCount = 0,
                dexEntryCount = 0,
                errorMessage = ex.message ?: "Failed to read archive",
            )
        }
    }
}
