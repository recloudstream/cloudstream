package com.lagradost.cloudstream4.data

import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.reader.MultiDexFileReader
import com.lagradost.cloudstream4.DesktopPaths
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Translates Android `.cs3` archives containing Dalvik bytecode (`classes.dex`, `classes2.dex`, ...)
 * into cached JVM `.jar` files using dex2jar so CloudStream extensions can load on desktop JVM.
 */
object DexPluginTranslator {

    private val cacheDir: File by lazy {
        File(DesktopPaths.cacheDir, "jvm-plugins").apply { mkdirs() }
    }

    /**
     * Returns a JVM-loadable JAR for [pluginFile]:
     * - If it already contains `.class` entries, returns [pluginFile] directly.
     * - If it contains `.dex` entries, translates them into a cached JAR under [targetCacheDir].
     */
    fun toJvmJar(pluginFile: File, targetCacheDir: File = cacheDir): Result<File> = runCatching {
        require(pluginFile.exists() && pluginFile.isFile) { "Plugin file does not exist: ${pluginFile.name}" }
        val info = PluginArchiveInspector.inspect(pluginFile)
        if (info.compatibility == PluginCompatibility.JvmCompatible) {
            return@runCatching pluginFile
        }
        require(info.compatibility == PluginCompatibility.AndroidDexOnly) {
            info.errorMessage ?: "Plugin archive contains no loadable .dex or .class bytecode"
        }

        targetCacheDir.mkdirs()
        val cacheKey = sha256Short(pluginFile)
        val cachedJar = File(targetCacheDir, "${pluginFile.nameWithoutExtension}-$cacheKey.jar")
        if (cachedJar.exists() && cachedJar.length() > 0L) {
            return@runCatching cachedJar
        }

        val tempJar = File.createTempFile(pluginFile.nameWithoutExtension, ".jar.tmp", targetCacheDir)
        try {
            val dexBytes = pluginFile.readBytes()
            val reader = MultiDexFileReader.open(dexBytes)
            Dex2jar.from(reader)
                .reUseReg(false)
                .topoLogicalSort()
                .skipDebug(true)
                .optimizeSynchronized(false)
                .printIR(false)
                .noCode(false)
                .skipExceptions(false)
                .to(tempJar.toPath())

            require(tempJar.exists() && tempJar.length() > 0L) {
                "dex2jar produced an empty JAR for ${pluginFile.name}"
            }

            try {
                Files.move(
                    tempJar.toPath(),
                    cachedJar.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempJar.toPath(),
                    cachedJar.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            cachedJar
        } finally {
            if (tempJar.exists()) tempJar.delete()
        }
    }

    /**
     * Checks whether [archive] has a `manifest.json` inside it, returning it even after translation.
     */
    fun readManifest(pluginFile: File): PluginManifestJson? = runCatching {
        ZipFile(pluginFile).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: return@use null
            val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            DesktopStorage.json.decodeFromString<PluginManifestJson>(text)
        }
    }.getOrNull()

    private fun sha256Short(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().take(8).joinToString("") { "%02x".format(it) }
    }
}
