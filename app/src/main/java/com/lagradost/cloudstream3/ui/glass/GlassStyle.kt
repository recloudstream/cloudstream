package com.lagradost.cloudstream3.ui.glass

import org.json.JSONObject

/** Komponen yang bisa diatur sendiri. GLOBAL dipakai semua yang tidak diatur sendiri. */
enum class GlassPart(val key: String) {
    GLOBAL("global"), TAB_BAR("tabbar"), NAV_BAR("navbar"), TOP_BAR("topbar"),
    SETTINGS("settings"), DIALOG("dialog"), PLAYER("player"), SHEET("sheet"),
    CARD("card"), MENU("menu"),
}

/** Urutannya sama dengan string-array glass_params. */
enum class GlassParam(val key: String, val default: Int, val max: Int = 100) {
    INTENSITY("intensity", 100),
    BLUR("blur", 50),
    OPACITY("opacity", 55),
    REFRACTION("refraction", 35),
    DISTORTION("distortion", 0),
    REFLECTION("reflection", 35),
    HIGHLIGHT("highlight", 55),
    SPECULAR("specular", 25),
    TINT("tint", 15),
    BORDER("border", 40),
    GLOW("glow", 10),
    SHADOW("shadow", 30),
    RADIUS("radius", 22, 40),
    DEPTH("depth", 25),
    BRIGHTNESS("brightness", 50),
    FROST("frost", 10),
    BLUR_STYLE("style", 1, 2), // 0 lembut, 1 cerah (jenuh), 2 matte
}

data class GlassStyle(val enabled: Boolean, val color: Int, val values: List<Int>) {
    operator fun get(param: GlassParam) = values[param.ordinal]

    /** Kekuatan 0..1 sebuah efek, sudah dikalikan intensitas. */
    fun amount(param: GlassParam): Float =
        this[param].toFloat() / param.max * this[GlassParam.INTENSITY] / 100f
}

fun glassKey(part: GlassPart, name: String) = "glass_${part.key}_$name"

fun resolveStyle(part: GlassPart, get: (String) -> Any?): GlassStyle {
    val own = part != GlassPart.GLOBAL && get(glassKey(part, "global")) == false
    val scope = if (own) part else GlassPart.GLOBAL
    val enabled = get(glassKey(GlassPart.GLOBAL, "enabled")) != false &&
            (!own || get(glassKey(part, "enabled")) != false)
    return GlassStyle(
        enabled,
        get(glassKey(scope, "color")) as? Int ?: 0,
        GlassParam.entries.map {
            (get(glassKey(scope, it.key)) as? Int ?: it.default).coerceIn(0, it.max)
        },
    )
}

enum class GlassPreset(val values: Map<GlassParam, Int>) {
    DEFAULT(emptyMap()),
    CLEAR(
        mapOf(
            GlassParam.BLUR to 15, GlassParam.OPACITY to 22, GlassParam.BORDER to 55,
            GlassParam.HIGHLIGHT to 70, GlassParam.FROST to 0, GlassParam.REFLECTION to 25,
        )
    ),
    FROSTED(
        mapOf(
            GlassParam.BLUR to 85, GlassParam.OPACITY to 68, GlassParam.FROST to 55,
            GlassParam.REFLECTION to 20, GlassParam.BLUR_STYLE to 0,
        )
    ),
    CRYSTAL(
        mapOf(
            GlassParam.BLUR to 30, GlassParam.OPACITY to 30, GlassParam.REFRACTION to 80,
            GlassParam.REFLECTION to 60, GlassParam.HIGHLIGHT to 90, GlassParam.SPECULAR to 60,
            GlassParam.BORDER to 65, GlassParam.GLOW to 30,
        )
    ),
    DARK(
        mapOf(
            GlassParam.BRIGHTNESS to 5, GlassParam.OPACITY to 75, GlassParam.HIGHLIGHT to 25,
            GlassParam.REFLECTION to 15, GlassParam.SHADOW to 50, GlassParam.SPECULAR to 10,
        )
    ),
    MINIMAL(
        mapOf(
            GlassParam.BLUR to 20, GlassParam.OPACITY to 82, GlassParam.REFRACTION to 0,
            GlassParam.REFLECTION to 0, GlassParam.HIGHLIGHT to 12, GlassParam.SPECULAR to 0,
            GlassParam.BORDER to 15, GlassParam.GLOW to 0, GlassParam.SHADOW to 0,
            GlassParam.DEPTH to 0, GlassParam.FROST to 0,
        )
    ),
}

/** Perubahan pengaturan untuk "terapkan preset ke semua komponen". */
fun presetEdits(values: Map<GlassParam, Int>, color: Int = 0): Map<String, Any> = buildMap {
    GlassParam.entries.forEach {
        put(glassKey(GlassPart.GLOBAL, it.key), values[it] ?: it.default)
    }
    put(glassKey(GlassPart.GLOBAL, "color"), color)
    put(glassKey(GlassPart.GLOBAL, "enabled"), true)
    GlassPart.entries.filter { it != GlassPart.GLOBAL }.forEach {
        put(glassKey(it, "global"), true)
    }
}

/** Preset buatan pengguna disimpan sebagai satu teks JSON: nama -> nilai. */
object CustomPresets {
    fun names(json: String?): List<String> =
        parse(json).keys().asSequence().toList().sorted()

    fun save(json: String?, name: String, style: GlassStyle): String {
        val preset = JSONObject()
        GlassParam.entries.forEach { preset.put(it.key, style[it]) }
        preset.put("color", style.color)
        return parse(json).put(name, preset).toString()
    }

    fun rename(json: String?, from: String, to: String): String {
        val all = parse(json)
        val preset = all.optJSONObject(from) ?: return all.toString()
        all.remove(from)
        return all.put(to, preset).toString()
    }

    fun delete(json: String?, name: String): String =
        parse(json).apply { remove(name) }.toString()

    fun edits(json: String?, name: String): Map<String, Any> {
        val preset = parse(json).optJSONObject(name) ?: return emptyMap()
        val values = GlassParam.entries.filter { preset.has(it.key) }
            .associateWith { preset.optInt(it.key, it.default) }
        return presetEdits(values, preset.optInt("color", 0))
    }

    private fun parse(json: String?): JSONObject =
        runCatching { JSONObject(json ?: "{}") }.getOrElse { JSONObject() }
}
