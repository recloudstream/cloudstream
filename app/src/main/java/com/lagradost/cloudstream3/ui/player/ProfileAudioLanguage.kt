package com.lagradost.cloudstream3.ui.player

/** Resolve the active profile on each access, even when the player survives a profile switch. */
internal class ProfileAudioLanguage(
    private val account: () -> String,
    private val read: (String) -> String?,
    private val write: (String, String?) -> Unit,
) {
    private val key get() = "${account()}/$PREFERRED_AUDIO_LANGUAGE_KEY"

    var language: String?
        get() = read(key)
        set(value) = write(key, value)
}
