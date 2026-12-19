package com.lagradost.cloudstream3.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAudioLanguageTest {
    private var account = "0"
    private val saved = mutableMapOf<String, String?>()
    private val preference = ProfileAudioLanguage(
        account = { account },
        read = { saved[it] },
        write = { key, value -> saved[key] = value },
    )

    @Test
    fun switchingProfilesReadsExistingPreferencesWithoutRestarting() {
        saved["0/preferred_audio_language"] = "ar"
        saved["1/preferred_audio_language"] = "en"
        assertEquals("ar", preference.language)
        account = "1"
        assertEquals("en", preference.language)
        account = "0"
        assertEquals("ar", preference.language)
    }

    @Test
    fun newProfileDoesNotInheritLanguageAndClearingIsLocal() {
        preference.language = "ar"
        account = "1"
        assertNull(preference.language)
        preference.language = "ja"
        assertEquals("ja", saved["1/preferred_audio_language"])
        preference.language = null
        assertNull(preference.language)
        account = "0"
        assertEquals("ar", preference.language)
    }
}
