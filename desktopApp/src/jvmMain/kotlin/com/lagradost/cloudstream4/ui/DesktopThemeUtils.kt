package com.lagradost.cloudstream4.ui

import com.lagradost.cloudstream4.theme.CloudStreamPrimaryColor
import com.lagradost.cloudstream4.theme.CloudStreamThemeMode

object DesktopThemeUtils {
    val themeModeEntries: Map<String, String> = linkedMapOf(
        CloudStreamThemeMode.Dark.name to "Dark (Default)",
        CloudStreamThemeMode.Amoled.name to "AMOLED Black",
        CloudStreamThemeMode.AmoledLight.name to "AMOLED Light",
        CloudStreamThemeMode.Light.name to "Light",
        CloudStreamThemeMode.Dracula.name to "Dracula",
        CloudStreamThemeMode.Lavender.name to "Lavender",
        CloudStreamThemeMode.SilentBlue.name to "Silent Blue",
        CloudStreamThemeMode.FollowSystem.name to "Follow System",
    )

    val primaryColorEntries: Map<String, String> = linkedMapOf(
        "Normal" to "CloudStream Indigo",
        "BLUE" to "Blue",
        "PURPLE" to "Purple",
        "GREEN" to "Teal",
        "GREEN_APPLE" to "Green Apple",
        "RED" to "Red",
        "BANANA" to "Banana",
        "PARTY" to "Coral",
        "PINK" to "Pink",
        "CARNATION_PINK" to "Carnation Pink",
        "ORANGE" to "Orange",
        "DANDELION_YELLOW" to "Dandelion Yellow",
        "COOL_BLUE" to "Cool Blue",
        "LAVENDER" to "Lavender",
        "GREY" to "Grey",
    )

    fun parseThemeMode(raw: String): CloudStreamThemeMode =
        CloudStreamThemeMode.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: CloudStreamThemeMode.Dark

    fun parsePrimaryColor(raw: String): CloudStreamPrimaryColor = when (raw.uppercase()) {
        "NORMAL", "" -> CloudStreamPrimaryColor.NORMAL
        else -> CloudStreamPrimaryColor.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: CloudStreamPrimaryColor.NORMAL
    }
}
