package com.lagradost.cloudstream3.ui.glass

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import java.util.Random

enum class GlassQuality { HIGH, BALANCED, PERFORMANCE }

/** Keadaan bersama: pengaturan, warna tema, dan kualitas render. */
object Glass {
    private var prefs: SharedPreferences? = null
    private val cache = HashMap<GlassPart, GlassStyle>()

    /** Naik setiap pengaturan berubah, supaya view tahu harus digambar ulang. */
    var version = 0
        private set

    var density = 2f
        private set
    var accent = 0xFF3D50FA.toInt()
        private set
    var surface = 0xFF161616.toInt()
        private set
    var darkTheme = true
        private set
    var quality = GlassQuality.PERFORMANCE
        private set
    var detectedQuality = GlassQuality.PERFORMANCE
        private set

    /** Posisi kilau (0..1): mengikuti sentuhan / gulir. */
    var shift = 0f
    var phase = 0f // gerakan kilau dinamis

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key?.startsWith("glass_") == true) {
            cache.clear()
            version++
            quality = chosenQuality()
        }
    }

    /** Dipanggil setelah tema Activity diterapkan. */
    fun load(activity: Activity) {
        prefs = PreferenceManager.getDefaultSharedPreferences(activity.applicationContext).also {
            it.registerOnSharedPreferenceChangeListener(listener)
        }
        density = activity.resources.displayMetrics.density
        accent = activity.colorFromAttribute(R.attr.colorPrimary)
        surface = activity.colorFromAttribute(R.attr.boxItemBackground)
        darkTheme = ColorUtils.calculateLuminance(
            activity.colorFromAttribute(R.attr.primaryBlackBackground)
        ) < 0.5
        detectedQuality = detect(activity)
        quality = chosenQuality()
        cache.clear()
        version++
    }

    fun prefs() = prefs

    fun style(part: GlassPart): GlassStyle = cache.getOrPut(part) {
        val all = prefs?.all ?: emptyMap<String, Any?>()
        resolveStyle(part) { all[it] }
    }

    fun flag(key: String, default: Boolean) = prefs?.getBoolean(key, default) ?: default
    fun number(key: String, default: Int) = prefs?.getInt(key, default) ?: default
    fun text(key: String, default: String) = prefs?.getString(key, default) ?: default

    /** Efek bergerak terus (parallax, kilau) dimatikan pada kualitas Performa. */
    fun richMotion() = flag("glass_anim", true) && quality != GlassQuality.PERFORMANCE

    fun duration(): Long =
        if (!flag("glass_anim", true)) 0L
        else number("glass_anim_duration", 250) * 100L / number("glass_anim_speed", 100).coerceAtLeast(25)

    fun interpolator(): Interpolator =
        if (flag("glass_spring", true)) OvershootInterpolator(1.3f) else DecelerateInterpolator()

    private fun chosenQuality() = when (text("glass_quality", "auto")) {
        "high" -> GlassQuality.HIGH
        "balanced" -> GlassQuality.BALANCED
        "performance" -> GlassQuality.PERFORMANCE
        else -> detectedQuality
    }

    private fun detect(context: Context): GlassQuality {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        val gigabytes = memory.totalMem / 1e9
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager?.isLowRamDevice != false ||
                    gigabytes < 3.5 || isLayout(TV) -> GlassQuality.PERFORMANCE

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && gigabytes >= 5.5 -> GlassQuality.HIGH
            else -> GlassQuality.BALANCED
        }
    }
}

/**
 * Permukaan "kaca": blur latar (kalau ada [backdrop]), warna tembus, pantulan, kilau,
 * butiran frost, garis tepi, dan pendar. Semua nilainya dibaca saat menggambar, jadi
 * perubahan pengaturan langsung terlihat setelah invalidate.
 */
open class GlassDrawable(
    private val part: GlassPart,
    private val topOnly: Boolean = false, // hanya sudut atas yang bulat (bottom sheet)
    private val rimOnly: Boolean = false, // hanya kilau & tepi, digambar di atas isi kartu
    private val oval: Boolean = false,
) : Drawable() {
    var fixedRadius: Float? = null
    var backdrop: Backdrop? = null
    var windowBlurred = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    private var builtStyle: GlassStyle? = null
    private var builtShift = -1f
    private var fill = 0
    private var reflection: Shader? = null
    private var depth: Shader? = null
    private var specular: Shader? = null
    private var highlight: Shader? = null
    private var sheen: LinearGradient? = null
    private val sheenMatrix = Matrix()

    private fun radius(style: GlassStyle) =
        fixedRadius ?: (style[GlassParam.RADIUS] * Glass.density)

    override fun onBoundsChange(bounds: Rect) {
        builtStyle = null
    }

    private fun build(style: GlassStyle) {
        builtStyle = style
        builtShift = Glass.shift
        rect.set(bounds)
        rect.inset(0.5f, 0.5f)
        path.reset()
        val r = radius(style)
        when {
            oval -> path.addOval(rect, Path.Direction.CW)
            topOnly -> path.addRoundRect(rect, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
            else -> path.addRoundRect(rect, r, r, Path.Direction.CW)
        }

        val appearance = Glass.text("glass_appearance", "auto")
        val light = appearance == "light" || (appearance == "auto" && !Glass.darkTheme)
        val brightness = style[GlassParam.BRIGHTNESS] / 100f
        var base = if (light) {
            ColorUtils.blendARGB(Color.WHITE, 0xFF8E95A3.toInt(), (1 - brightness) * 0.5f)
        } else {
            ColorUtils.blendARGB(0xFF0B0D12.toInt(), Color.WHITE, brightness * 0.22f)
        }
        // Teks mengikuti tema, jadi kaca yang berlawanan dengan tema dibatasi supaya terbaca.
        if (light && Glass.darkTheme) base = ColorUtils.blendARGB(base, 0xFF101218.toInt(), 0.68f)
        if (!light && !Glass.darkTheme) base = ColorUtils.blendARGB(base, Color.WHITE, 0.68f)
        val tint = if (style.color != 0) style.color else Glass.accent
        var alpha = 0.12f + style[GlassParam.OPACITY] / 100f * 0.86f
        val floating = part == GlassPart.DIALOG || part == GlassPart.SHEET || part == GlassPart.MENU
        if (floating && !windowBlurred) alpha = alpha.coerceAtLeast(0.9f)
        // tanpa blur (kualitas Performa / Android lama), teks di balik tab bar harus tertutup
        val unblurred = backdrop == null || Glass.quality == GlassQuality.PERFORMANCE
        if (part == GlassPart.TAB_BAR && unblurred) alpha = alpha.coerceAtLeast(0.95f)
        fill = ColorUtils.setAlphaComponent(
            ColorUtils.blendARGB(base, tint, style.amount(GlassParam.TINT) * 0.7f),
            (alpha * 255).toInt(),
        )

        val w = rect.width()
        val h = rect.height()
        fun white(strength: Float) = Color.argb((strength.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255)
        val cheap = Glass.quality == GlassQuality.PERFORMANCE
        reflection = style.amount(GlassParam.REFLECTION).takeIf { it > 0 && !cheap }?.let {
            LinearGradient(0f, rect.top, 0f, rect.top + h * 0.55f, white(it * 0.28f), 0, Shader.TileMode.CLAMP)
        }
        depth = style.amount(GlassParam.DEPTH).takeIf { it > 0 && !cheap }?.let {
            LinearGradient(
                0f, rect.top + h * 0.6f, 0f, rect.bottom, 0,
                Color.argb((it * 80).toInt(), 0, 0, 0), Shader.TileMode.CLAMP
            )
        }
        specular = style.amount(GlassParam.SPECULAR).takeIf { it > 0 && !cheap }?.let {
            RadialGradient(
                rect.left + w * (0.15f + Glass.shift * 0.7f), rect.top,
                maxOf(h, w * 0.35f).coerceAtLeast(1f), white(it * 0.4f), 0, Shader.TileMode.CLAMP
            )
        }
        highlight = style.amount(GlassParam.HIGHLIGHT).takeIf { it > 0 }?.let {
            LinearGradient(0f, rect.top, 0f, rect.top + h * 0.5f, white(it), 0, Shader.TileMode.CLAMP)
        }
        sheen = LinearGradient(
            0f, 0f, w * 0.35f, h, intArrayOf(0, white(0.14f), 0), null, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val style = Glass.style(part)
        if (style !== builtStyle || Glass.shift != builtShift) build(style)
        paint.style = Paint.Style.FILL
        paint.shader = null

        if (!style.enabled) {
            if (rimOnly) return
            paint.color = if (part == GlassPart.PLAYER) 0x66000000 else Glass.surface
            canvas.drawPath(path, paint)
            return
        }

        if (!rimOnly) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                backdrop?.draw(canvas, path, bounds, radius(style), style)
            }
            paint.color = fill
            canvas.drawPath(path, paint)
        }
        fun layer(shader: Shader?) {
            if (shader == null) return
            paint.color = Color.BLACK // alpha penuh; warnanya dari shader
            paint.shader = shader
            canvas.drawPath(path, paint)
        }
        layer(reflection)
        layer(depth)
        layer(specular)
        val frost = style.amount(GlassParam.FROST)
        if (!rimOnly && frost > 0 && Glass.quality != GlassQuality.PERFORMANCE) {
            paint.shader = noise
            paint.color = Color.argb((frost * 60).toInt(), 255, 255, 255)
            canvas.drawPath(path, paint)
        }
        if (part == GlassPart.TAB_BAR && Glass.richMotion() && Glass.flag("glass_movement", false)) {
            sheenMatrix.setTranslate(rect.left + (Glass.phase * 1.6f - 0.4f) * rect.width(), rect.top)
            sheen?.setLocalMatrix(sheenMatrix)
            layer(sheen)
        }

        paint.shader = null
        paint.style = Paint.Style.STROKE
        val glow = style.amount(GlassParam.GLOW)
        if (glow > 0) {
            val tint = if (style.color != 0) style.color else Glass.accent
            paint.strokeWidth = 4 * Glass.density
            paint.color = ColorUtils.setAlphaComponent(tint, (glow * 130).toInt())
            canvas.drawPath(path, paint)
        }
        paint.strokeWidth = Glass.density
        paint.color = Color.argb((style.amount(GlassParam.BORDER) * 110).toInt(), 255, 255, 255)
        canvas.drawPath(path, paint)
        highlight?.let {
            paint.strokeWidth = 1.5f * Glass.density
            paint.color = Color.BLACK
            paint.shader = it
            canvas.drawPath(path, paint)
        }
    }

    override fun getOutline(outline: Outline) {
        val style = Glass.style(part)
        val r = radius(style)
        when {
            oval -> outline.setOval(bounds)
            topOnly -> outline.setRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom + r.toInt(), r)
            else -> outline.setRoundRect(bounds, r)
        }
        outline.alpha = 0.15f + style.amount(GlassParam.SHADOW) * 0.85f
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        /** Butiran halus untuk efek frost, dibuat sekali. */
        val noise: Shader by lazy {
            val random = Random(7)
            val pixels = IntArray(64 * 64) { Color.argb(random.nextInt(256), 255, 255, 255) }
            val bitmap = Bitmap.createBitmap(pixels, 64, 64, Bitmap.Config.ARGB_8888)
            BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}

// Dipakai dari res/drawable-v24 (<drawable class="...">), jadi perlu konstruktor kosong.
class GlassDialogDrawable : GlassDrawable(GlassPart.DIALOG)
class GlassSheetDrawable : GlassDrawable(GlassPart.SHEET, topOnly = true)
class GlassMenuDrawable : GlassDrawable(GlassPart.MENU)
class GlassPlayerPanelDrawable : GlassDrawable(GlassPart.PLAYER)
class GlassPlayerCircleDrawable : GlassDrawable(GlassPart.PLAYER, oval = true)

/**
 * Wadah isi layar yang gambarnya direkam ke RenderNode, supaya bisa dipakai lagi
 * (diburamkan) oleh permukaan kaca di atasnya tanpa menggambar isi dua kali.
 */
class BackdropSource @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {

    var capture = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var node: Any? = null

    @get:RequiresApi(Build.VERSION_CODES.Q)
    val content: RenderNode
        get() = node as? RenderNode ?: RenderNode("backdrop").also { node = it }

    override fun dispatchDraw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && capture && canvas.isHardwareAccelerated) {
            val target = content
            target.setPosition(0, 0, width, height)
            val recording = target.beginRecording()
            try {
                super.dispatchDraw(recording)
            } finally {
                target.endRecording()
            }
            canvas.drawRenderNode(target)
        } else {
            super.dispatchDraw(canvas)
        }
    }
}

/** Blur latar untuk satu view, mengambil isi dari [source]. */
@RequiresApi(Build.VERSION_CODES.S)
class Backdrop(private val source: BackdropSource, private val owner: View) {
    private val node = RenderNode("glass")
    private val from = IntArray(2)
    private val to = IntArray(2)
    private var built: Any? = null

    fun draw(canvas: Canvas, clip: Path, bounds: Rect, radius: Float, style: GlassStyle) {
        if (!source.capture || !canvas.isHardwareAccelerated || !source.content.hasDisplayList()) return
        if (Glass.quality == GlassQuality.PERFORMANCE) return
        val high = Glass.quality == GlassQuality.HIGH
        val blur = style.amount(GlassParam.BLUR) * (if (high) 40 else 24) * Glass.density
        if (blur < 1f) return

        node.setPosition(0, 0, bounds.width(), bounds.height())
        val key = listOf(style, Glass.quality, bounds.width(), bounds.height(), radius)
        if (key != built) {
            built = key
            node.setRenderEffect(effect(blur, bounds, radius, style, high))
        }
        source.getLocationInWindow(from)
        owner.getLocationInWindow(to)
        val recording = node.beginRecording()
        recording.translate((from[0] - to[0]).toFloat(), (from[1] - to[1]).toFloat())
        recording.drawRenderNode(source.content)
        node.endRecording()

        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRenderNode(node)
        canvas.restore()
    }

    private fun effect(
        blur: Float, bounds: Rect, radius: Float, style: GlassStyle, high: Boolean,
    ): RenderEffect {
        var effect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        val saturation = when (style[GlassParam.BLUR_STYLE]) {
            1 -> 1.6f
            2 -> 0.35f
            else -> 1f
        }
        if (saturation != 1f) {
            val matrix = ColorMatrix().apply { setSaturation(saturation) }
            effect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix), effect)
        }
        val lens = style.amount(GlassParam.REFRACTION)
        val wave = style.amount(GlassParam.DISTORTION)
        if (high && (lens > 0 || wave > 0) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            effect = RenderEffect.createChainEffect(lensEffect(bounds, radius, lens, wave), effect)
        }
        return effect
    }

    /** Pembiasan di tepi (lensa) dan gelombang halus. Butuh Android 13. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun lensEffect(bounds: Rect, radius: Float, lens: Float, wave: Float): RenderEffect {
        val shader = RuntimeShader(LENS)
        shader.setFloatUniform("size", bounds.width().toFloat(), bounds.height().toFloat())
        shader.setFloatUniform("radius", radius.coerceAtLeast(1f))
        shader.setFloatUniform("lens", lens * 28 * Glass.density)
        shader.setFloatUniform("wave", wave * 6 * Glass.density)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    private companion object {
        const val LENS = """
            uniform shader content;
            uniform float2 size;
            uniform float radius;
            uniform float lens;
            uniform float wave;
            half4 main(float2 p) {
                float2 center = size * 0.5;
                float2 q = abs(p - center) - (center - radius);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
                float edge = clamp(1.0 + d / radius, 0.0, 1.0);
                float2 dir = normalize(p - center + 0.001);
                float2 o = p - dir * edge * edge * lens;
                o += float2(sin(p.y * 0.06), sin(p.x * 0.06)) * wave;
                return content.eval(o);
            }
        """
    }
}
