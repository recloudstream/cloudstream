package com.lagradost.cloudstream4

import com.mihon.common.preference.PreferenceData
import com.mihon.common.preference.PreferenceStore
import kotlinx.coroutines.flow.Flow

enum class DesktopPlayerKind(val displayName: String) {
    Auto("Auto-detect (MPV / VLC / Default)"),
    Mpv("MPV"),
    Vlc("VLC Media Player"),
    PotPlayer("PotPlayer"),
    MpcHc("MPC-HC"),
    Ffplay("FFplay"),
    Custom("Custom Executable"),
    SystemDefault("System Default"),
}

/**
 * Desktop-only settings stored inside the same persistent [PreferenceStore] as [AppSettings].
 */
class DesktopPreferences(private val store: PreferenceStore = defaultPreferenceStore()) {
    val playerKind: PreferenceData<String> = store.getString("desktop_player_kind", DesktopPlayerKind.Auto.name)
    val customPlayerPath: PreferenceData<String> = store.getString("desktop_custom_player_path", "")
    val customPlayerArgs: PreferenceData<String> = store.getString(
        "desktop_custom_player_args",
        "{url}"
    )
    val preferFullscreen: PreferenceData<Boolean> = store.getBoolean("desktop_player_fullscreen", false)
    val rememberWindowBounds: PreferenceData<Boolean> = store.getBoolean("desktop_remember_window", true)
    val defaultProviderName: PreferenceData<String> = store.getString("desktop_default_provider", "")
    val showHeroBanner: PreferenceData<Boolean> = store.getBoolean("desktop_show_hero_banner", true)
    val gridPosterSizeDp: PreferenceData<Int> = store.getInt("desktop_grid_poster_size_dp", 168)

    val playerKindChanges: Flow<String> get() = playerKind.changes()

    fun resolvedPlayerKind(): DesktopPlayerKind =
        runCatching { DesktopPlayerKind.valueOf(playerKind.get()) }.getOrDefault(DesktopPlayerKind.Auto)

    fun exportAll(): Map<String, String> =
        store.getAll().mapValues { (_, v) -> v?.toString().orEmpty() }

    fun importAll(values: Map<String, String>) {
        // Store known string keys cleanly through PreferenceStore APIs
        values.forEach { (key, value) ->
            when {
                value == "true" || value == "false" -> store.getBoolean(key).set(value.toBooleanStrict())
                key.endsWith("_key") && value.toIntOrNull() != null -> store.getInt(key).set(value.toInt())
                else -> store.getString(key).set(value)
            }
        }
    }
}
