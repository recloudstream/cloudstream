package com.lagradost.cloudstream3.ui

import com.lagradost.cloudstream3.ui.glass.CustomPresets
import com.lagradost.cloudstream3.ui.glass.GlassParam
import com.lagradost.cloudstream3.ui.glass.GlassPart
import com.lagradost.cloudstream3.ui.glass.GlassPreset
import com.lagradost.cloudstream3.ui.glass.presetEdits
import com.lagradost.cloudstream3.ui.glass.resolveStyle
import com.lagradost.cloudstream3.ui.player.smooth.DiagnosticLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassStyleTest {
    @Test
    fun componentFollowsGlobalUntilItHasItsOwnSettings() {
        val prefs = mutableMapOf<String, Any>("glass_global_blur" to 80, "glass_card_blur" to 5)
        assertEquals(80, resolveStyle(GlassPart.CARD, prefs::get)[GlassParam.BLUR])
        prefs["glass_card_global"] = false
        assertEquals(5, resolveStyle(GlassPart.CARD, prefs::get)[GlassParam.BLUR])
        prefs["glass_global_enabled"] = false
        assertFalse(resolveStyle(GlassPart.CARD, prefs::get).enabled)
    }

    @Test
    fun applyingAPresetResetsComponentsAndCustomPresetsRoundTrip() {
        val prefs = mutableMapOf<String, Any>("glass_card_global" to false)
        prefs.putAll(presetEdits(GlassPreset.FROSTED.values))
        val frosted = resolveStyle(GlassPart.CARD, prefs::get)
        assertEquals(85, frosted[GlassParam.BLUR])

        var json = CustomPresets.save(null, "punyaku", frosted)
        json = CustomPresets.rename(json, "punyaku", "baru")
        assertEquals(listOf("baru"), CustomPresets.names(json))
        val copy = mutableMapOf<String, Any>()
        copy.putAll(CustomPresets.edits(json, "baru"))
        assertEquals(frosted.values, resolveStyle(GlassPart.GLOBAL, copy::get).values)
        assertEquals(emptyList<String>(), CustomPresets.names(CustomPresets.delete(json, "baru")))
        assertTrue(CustomPresets.names("rusak{").isEmpty())
    }

    @Test
    fun diagnosticLogKeepsOnlyTheNewestEntries() {
        DiagnosticLog.clear()
        repeat(DiagnosticLog.MAX + 20) { DiagnosticLog.info("baris $it") }
        val lines = DiagnosticLog.text().lines()
        assertEquals(DiagnosticLog.MAX, lines.size)
        assertTrue(lines.first().endsWith("baris 20"))
        DiagnosticLog.clear()
    }
}
