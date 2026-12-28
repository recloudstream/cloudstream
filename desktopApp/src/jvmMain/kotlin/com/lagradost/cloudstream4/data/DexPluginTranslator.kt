package com.lagradost.cloudstream4.data

import com.googlecode.d2j.Method
import com.googlecode.d2j.dex.Dex2jar
import com.googlecode.d2j.dex.DexExceptionHandler
import com.googlecode.d2j.node.DexMethodNode
import com.googlecode.d2j.reader.MultiDexFileReader
import com.lagradost.cloudstream4.DesktopPaths
import org.objectweb.asm.MethodVisitor
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Translates Android `.cs3` archives containing Dalvik bytecode (`classes.dex`, `classes2.dex`, ...)
 * into cached JVM `.jar` files using dex2jar.
 *
 * Uses [Dex2jar.doTranslate] to a temporary directory and packs the resulting `.class` files with
 * [ZipOutputStream], completely avoiding any dependency on the `jdk.zipfs` filesystem provider.
 * A lenient [DexExceptionHandler] logs per-method translation failures without aborting the plugin.
 */
object DexPluginTranslator {

    private const val CACHE_VERSION = "v4"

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
        if (info.compatibility == PluginCompatibility.JvmCompatible) return@runCatching pluginFile
        require(info.compatibility == PluginCompatibility.AndroidDexOnly) {
            info.errorMessage ?: "Plugin archive contains no loadable .dex or .class bytecode"
        }

        targetCacheDir.mkdirs()
        val cachedJar = File(targetCacheDir, "${pluginFile.nameWithoutExtension}-$CACHE_VERSION-${sha256Short(pluginFile)}.jar")
        if (cachedJar.exists() && cachedJar.length() > 0L) return@runCatching cachedJar

        val workDir = Files.createTempDirectory("cs3-d2j-").toFile()
        val tempJar = File.createTempFile(pluginFile.nameWithoutExtension, ".jar.tmp", targetCacheDir)
        try {
            val methodErrors = translateDex(pluginFile, workDir)
            val classFiles = workDir.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".class", ignoreCase = true) }
                .toList()
            require(classFiles.isNotEmpty()) {
                "dex2jar produced no .class files for ${pluginFile.name} (method errors: $methodErrors)"
            }
            packTranslatedJar(tempJar, workDir, classFiles, pluginFile)
            moveAtomic(tempJar, cachedJar)
            cachedJar
        } finally {
            runCatching { workDir.deleteRecursively() }
            if (tempJar.exists()) tempJar.delete()
        }
    }

    private fun translateDex(pluginFile: File, workDir: File): Int {
        var methodErrors = 0
        val reader = MultiDexFileReader.open(pluginFile.readBytes())
        val lenientHandler = createLenientHandler(pluginFile.name) { methodErrors++ }
        Dex2jar.from(reader)
            .withExceptionHandler(lenientHandler)
            .reUseReg(false)
            .topoLogicalSort()
            .skipDebug(true)
            .optimizeSynchronized(false)
            .printIR(false)
            .noCode(false)
            .skipExceptions(false)
            .dontSanitizeNames(true)
            .computeFrames(true)
            .doTranslate(workDir.toPath())
        return methodErrors
    }

    private fun createLenientHandler(pluginName: String, onMethodError: () -> Unit): DexExceptionHandler =
        object : DexExceptionHandler {
            override fun handleFileException(e: Exception) {
                System.err.println("[DexPluginTranslator] File warning in $pluginName: ${e.message}")
            }

            override fun handleMethodTranslateException(
                method: Method,
                methodNode: DexMethodNode,
                mv: MethodVisitor,
                e: Exception,
            ) {
                onMethodError()
                emitStubMethod(mv, method, e)
                System.err.println("[DexPluginTranslator] Method warning in $pluginName (${method.owner}.${method.name}): ${e.message}")
            }
        }

    private fun emitStubMethod(mv: MethodVisitor, method: Method, e: Exception) {
        runCatching {
            mv.visitCode()
            mv.visitTypeInsn(org.objectweb.asm.Opcodes.NEW, "java/lang/UnsupportedOperationException")
            mv.visitInsn(org.objectweb.asm.Opcodes.DUP)
            mv.visitLdcInsn("Untranslated method ${method.owner}.${method.name}: ${e.message ?: e::class.simpleName}")
            mv.visitMethodInsn(
                org.objectweb.asm.Opcodes.INVOKESPECIAL,
                "java/lang/UnsupportedOperationException",
                "<init>",
                "(Ljava/lang/String;)V",
                false,
            )
            mv.visitInsn(org.objectweb.asm.Opcodes.ATHROW)
            mv.visitMaxs(3, 16)
            mv.visitEnd()
        }
    }

    private fun packTranslatedJar(tempJar: File, workDir: File, classFiles: List<File>, pluginFile: File) {
        ZipOutputStream(tempJar.outputStream().buffered()).use { zos ->
            val basePath = workDir.toPath()
            for (cf in classFiles) {
                val entryName = basePath.relativize(cf.toPath()).toString().replace(File.separatorChar, '/')
                zos.putNextEntry(ZipEntry(entryName))
                cf.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            copyResourceEntries(pluginFile, zos)
        }
    }

    private fun copyResourceEntries(pluginFile: File, zos: ZipOutputStream) {
        ZipFile(pluginFile).use { orig ->
            val entries = orig.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || shouldSkipResourceEntry(entry.name)) continue
                runCatching {
                    zos.putNextEntry(ZipEntry(entry.name))
                    orig.getInputStream(entry).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun shouldSkipResourceEntry(name: String): Boolean {
        if (name.endsWith(".dex", ignoreCase = true) || name.endsWith(".class", ignoreCase = true)) return true
        return name.startsWith("META-INF/", ignoreCase = true) &&
            (name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA"))
    }

    private fun moveAtomic(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * Checks whether [pluginFile] has a `manifest.json` inside it.
     */
    fun readManifest(pluginFile: File): PluginManifestJson? = runCatching {
        ZipFile(pluginFile).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: return@use null
            val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            DesktopStorage.decodeJson<PluginManifestJson>(text)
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
