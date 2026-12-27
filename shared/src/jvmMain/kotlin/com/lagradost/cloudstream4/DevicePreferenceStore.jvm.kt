package com.lagradost.cloudstream4

import androidx.compose.runtime.Composable
import com.mihon.common.preference.JvmPreferenceStore
import java.io.File

internal fun defaultPreferencesFile(): File {
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val userHome = System.getProperty("user.home").orEmpty()
    val baseDir = when {
        osName.contains("win") -> {
            val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                ?: File(userHome, "AppData/Roaming").path
            File(appData, "CloudStream")
        }
        osName.contains("mac") -> File(userHome, "Library/Application Support/CloudStream")
        else -> {
            val xdgConfig = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                ?: File(userHome, ".config").path
            File(xdgConfig, "CloudStream")
        }
    }
    return File(baseDir, "preferences.properties")
}

internal val jvmPreferenceStore: JvmPreferenceStore by lazy {
    JvmPreferenceStore(defaultPreferencesFile())
}

/** Shared persistent settings instance for JVM desktop. */
internal val settings: AppSettings by lazy {
    AppSettings(preferences = jvmPreferenceStore)
}

fun defaultPreferenceStore(): JvmPreferenceStore {
    return jvmPreferenceStore
}

@Composable
actual fun rememberAppSettings(): AppSettings {
    return settings
}

fun AppSettings(): AppSettings {
    return settings
}

fun AppSettings(file: File): AppSettings {
    return AppSettings(preferences = JvmPreferenceStore(file))
}
