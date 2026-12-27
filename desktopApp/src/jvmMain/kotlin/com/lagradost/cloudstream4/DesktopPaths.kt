package com.lagradost.cloudstream4

import java.awt.Desktop
import java.io.File
import java.net.URI
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

enum class DesktopOs {
    Windows,
    MacOS,
    Linux,
    Other,
}

object DesktopPaths {
    val currentOs: DesktopOs by lazy {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        when {
            os.contains("win") -> DesktopOs.Windows
            os.contains("mac") -> DesktopOs.MacOS
            os.contains("nix") || os.contains("nux") || os.contains("aix") -> DesktopOs.Linux
            else -> DesktopOs.Other
        }
    }

    val isWindows: Boolean get() = currentOs == DesktopOs.Windows

    val userHome: File by lazy {
        File(System.getProperty("user.home").orEmpty().ifBlank { "." })
    }

    val configDir: File by lazy {
        val dir = when (currentOs) {
            DesktopOs.Windows -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, "AppData/Roaming").path
                File(appData, "CloudStream")
            }
            DesktopOs.MacOS -> File(userHome, "Library/Application Support/CloudStream")
            else -> {
                val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, ".config").path
                File(xdg, "CloudStream")
            }
        }
        dir.apply { mkdirs() }
    }

    val cacheDir: File by lazy {
        val dir = when (currentOs) {
            DesktopOs.Windows -> {
                val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, "AppData/Local").path
                File(localAppData, "CloudStream/Cache")
            }
            DesktopOs.MacOS -> File(userHome, "Library/Caches/CloudStream")
            else -> {
                val xdg = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
                    ?: File(userHome, ".cache").path
                File(xdg, "CloudStream")
            }
        }
        dir.apply { mkdirs() }
    }

    val defaultDownloadsDir: File by lazy {
        val videosDir = when (currentOs) {
            DesktopOs.MacOS -> File(userHome, "Movies")
            else -> File(userHome, "Videos")
        }
        val base = if (videosDir.exists()) videosDir else userHome
        File(base, "CloudStream").apply { mkdirs() }
    }

    val pluginsDir: File by lazy {
        File(configDir, "plugins").apply { mkdirs() }
    }

    val imageCacheDir: File by lazy {
        File(cacheDir, "images").apply { mkdirs() }
    }

    val libraryFile: File get() = File(configDir, "library.json")
    val repositoriesFile: File get() = File(configDir, "repositories.json")
    val downloadsFile: File get() = File(configDir, "downloads.json")
    val playlistsFile: File get() = File(configDir, "playlists.json")
    val windowStateFile: File get() = File(configDir, "window.json")

    fun resolveDownloadsDir(configuredPath: String): File {
        val trimmed = configuredPath.trim()
        val dir = if (trimmed.isNotEmpty()) File(trimmed) else defaultDownloadsDir
        return runCatching {
            dir.apply { mkdirs() }
        }.getOrElse { defaultDownloadsDir }
    }

    fun openUrl(url: String): Boolean = runCatching {
        val uri = URI(url.trim())
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(uri)
            true
        } else {
            val cmd = when (currentOs) {
                DesktopOs.Windows -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
                DesktopOs.MacOS -> listOf("open", url)
                else -> listOf("xdg-open", url)
            }
            ProcessBuilder(cmd).start()
            true
        }
    }.getOrDefault(false)

    fun openFile(file: File): Boolean = runCatching {
        if (!file.exists()) return false
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(file)
            true
        } else {
            val cmd = when (currentOs) {
                DesktopOs.Windows -> listOf("explorer.exe", file.absolutePath)
                DesktopOs.MacOS -> listOf("open", file.absolutePath)
                else -> listOf("xdg-open", file.absolutePath)
            }
            ProcessBuilder(cmd).start()
            true
        }
    }.getOrDefault(false)

    fun revealInFileManager(file: File): Boolean = runCatching {
        val target = if (file.exists()) file else file.parentFile ?: return false
        when (currentOs) {
            DesktopOs.Windows -> {
                if (target.isFile) {
                    ProcessBuilder("explorer.exe", "/select,${target.absolutePath}").start()
                } else {
                    ProcessBuilder("explorer.exe", target.absolutePath).start()
                }
                true
            }
            DesktopOs.MacOS -> {
                if (target.isFile) {
                    ProcessBuilder("open", "-R", target.absolutePath).start()
                } else {
                    ProcessBuilder("open", target.absolutePath).start()
                }
                true
            }
            else -> {
                val folder = if (target.isFile) target.parentFile ?: target else target
                openFile(folder)
            }
        }
    }.getOrDefault(false)

    fun pickFolder(title: String, initialDir: File? = null): File? {
        var result: File? = null
        val action = Runnable {
            runCatching {
                val chooser = JFileChooser(initialDir?.takeIf { it.exists() } ?: userHome).apply {
                    dialogTitle = title
                    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                    isAcceptAllFileFilterUsed = false
                }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    result = chooser.selectedFile
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            action.run()
        } else {
            SwingUtilities.invokeAndWait(action)
        }
        return result
    }

    fun pickFile(
        title: String,
        extensions: List<String> = emptyList(),
        description: String = "Supported files",
        initialDir: File? = null,
    ): File? {
        var result: File? = null
        val action = Runnable {
            runCatching {
                val chooser = JFileChooser(initialDir?.takeIf { it.exists() } ?: userHome).apply {
                    dialogTitle = title
                    fileSelectionMode = JFileChooser.FILES_ONLY
                    if (extensions.isNotEmpty()) {
                        fileFilter = FileNameExtensionFilter(
                            "$description (${extensions.joinToString(", ") { "*.$it" }})",
                            *extensions.toTypedArray()
                        )
                    }
                }
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    result = chooser.selectedFile
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            action.run()
        } else {
            SwingUtilities.invokeAndWait(action)
        }
        return result
    }

    fun pickSaveFile(
        title: String,
        suggestedName: String,
        extension: String = "json",
        initialDir: File? = null,
    ): File? {
        var result: File? = null
        val action = Runnable {
            runCatching {
                val chooser = JFileChooser(initialDir?.takeIf { it.exists() } ?: userHome).apply {
                    dialogTitle = title
                    selectedFile = File(currentDirectory, suggestedName)
                    fileFilter = FileNameExtensionFilter(".$extension files", extension)
                }
                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                    val chosen = chooser.selectedFile
                    result = if (chosen.extension.isBlank()) {
                        File(chosen.parentFile, "${chosen.name}.$extension")
                    } else {
                        chosen
                    }
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            action.run()
        } else {
            SwingUtilities.invokeAndWait(action)
        }
        return result
    }
}
