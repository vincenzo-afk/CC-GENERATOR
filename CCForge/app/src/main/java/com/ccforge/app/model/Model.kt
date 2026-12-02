package com.ccforge.app.model

import com.ccforge.app.xml.XNode
import java.util.UUID

/** One editable numeric parameter of an effect, with its safe range and the Alight Motion property name. */
data class ParamDef(
    val key: String,
    val label: String,
    val min: Float,
    val max: Float,
    val default: Float,
    /** Alight Motion property name. Params sharing an amName with a component index form a vec3. */
    val amName: String = key,
    val component: Int = -1,
)

/** Color parameter (ARGB int). */
data class ColorParamDef(val key: String, val label: String, val default: Int, val amName: String = key)

/**
 * Verified effect registry (README §26, §52). Every Alight Motion ID here was observed in the
 * sample CCs. Property encodings that are NOT yet confirmed against Alight Motion are marked
 * [verifiedEncoding] = false and produce a validator warning on export.
 */
enum class EffectType(
    val label: String,
    val amId: String,
    val params: List<ParamDef>,
    val colors: List<ColorParamDef> = emptyList(),
    val verifiedEncoding: Boolean = true,
) {
    EXPOSURE(
        "Exposure", "com.alightcreative.effects.exposure", listOf(
            ParamDef("exposure", "Exposure", -3f, 3f, 0f),
            ParamDef("gamma", "Gamma", 0.1f, 4f, 1f),
            ParamDef("offset", "Offset", -1f, 1f, 0f),
        )
    ),
    BRIGHT_CONTRAST(
        "Brightness / Contrast", "com.alightcreative.effects.brightcont2", listOf(
            ParamDef("brightness", "Brightness", -1f, 1f, 0f),
            ParamDef("contrast", "Contrast", -1f, 2f, 0f),
        )
    ),
    SAT_VIB(
        "Saturation / Vibrance", "com.alightcreative.effects.satvib", listOf(
            ParamDef("saturation", "Saturation", -1f, 2f, 0f),
            ParamDef("vibrance", "Vibrance", -1f, 2f, 0f, amName = "vib"),
        )
    ),
    TEMPERATURE(
        "Color Temperature", "com.alightcreative.effects.colortemperature", listOf(
            ParamDef("temperature", "Temperature", -100f, 100f, 0f),
            ParamDef("strength", "Strength", 0f, 1f, 1f),
        )
    ),
    /** Colour wheels: each of lift/gamma/gain is a vec3 (hue°, amount, luminance) — confirmed from real AM files. */
    COLOR_TUNE(
        "ColorTune", "com.alightcreative.effects.colortune2", listOf(
            ParamDef("liftHue", "Lift hue", 0f, 360f, 0f, "lift", 0),
            ParamDef("liftAmt", "Lift amount", 0f, 1f, 0f, "lift", 1),
            ParamDef("liftLum", "Lift luma", -1f, 1f, 0f, "lift", 2),
            ParamDef("gammaHue", "Gamma hue", 0f, 360f, 0f, "gamma", 0),
            ParamDef("gammaAmt", "Gamma amount", 0f, 1f, 0f, "gamma", 1),
            ParamDef("gammaLum", "Gamma luma", -1f, 1f, 0f, "gamma", 2),
            ParamDef("gainHue", "Gain hue", 0f, 360f, 0f, "gain", 0),
            ParamDef("gainAmt", "Gain amount", 0f, 1f, 0f, "gain", 1),
            ParamDef("gainLum", "Gain luma", -1f, 1f, 0f, "gain", 2),
        ),
    ),
    HIGHLIGHT_SHADOW(
        "Highlights / Shadows", "com.alightcreative.effects.highlightshadow", listOf(
            ParamDef("highlights", "Highlights", -3f, 3f, 0f),
            ParamDef("shadows", "Shadows", -3f, 3f, 0f),
        )
    ),
    SHARPEN(
        "Sharpen", "com.alightcreative.effects.sharpen", listOf(
            ParamDef("strength", "Strength", 0f, 5f, 0.5f),
            ParamDef("radius", "Radius", 0.5f, 10f, 1f),
        )
    ),
    GAUSSIAN_BLUR(
        "Gaussian Blur", "com.alightcreative.effects.gaussianblur", listOf(
            ParamDef("strength", "Strength", 0f, 5f, 0.3f),
        )
    ),
    /** Tint is a vec3 (hue°, amount, luminance) — confirmed from CC 3. */
    COLORIZE(
        "Colorize", "com.alightcreative.effects.colorize", listOf(
            ParamDef("tintHue", "Tint hue", 0f, 360f, 260f, "tint", 0),
            ParamDef("tintAmt", "Tint amount", 0f, 1f, 0.3f, "tint", 1),
            ParamDef("tintLum", "Tint luma", -1f, 1f, 0f, "tint", 2),
        ),
    );

    val shortId: String get() = amId.substringAfterLast('.')
    fun param(key: String) = params.first { it.key == key }

    companion object {
        const val LIFT_ID = "com.alightcreative.effects.lift"
        fun byAmId(id: String): EffectType? = entries.firstOrNull { it.amId == id }
    }
}

/**
 * Colour-wheel maths for ColorTune/Colorize vec3 (hue°, amount, luma). An RGB offset is split into
 * its mean (luma) and a zero-sum chroma vector whose angle/length give hue/amount. Exactly invertible.
 */
object Wheel {
    private const val S3 = 1.7320508f
    fun toRgb(hueDeg: Float, amount: Float, lum: Float): FloatArray {
        val a = Math.toRadians(hueDeg.toDouble())
        val x = amount * kotlin.math.cos(a).toFloat(); val y = amount * kotlin.math.sin(a).toFloat()
        return floatArrayOf(2f / 3f * x + lum, -x / 3f + y / S3 + lum, -x / 3f - y / S3 + lum)
    }

    fun fromRgb(r: Float, g: Float, b: Float): FloatArray {
        val lum = (r + g + b) / 3f
        val cr = r - lum; val cg = g - lum; val cb = b - lum
        val x = cr - 0.5f * (cg + cb); val y = S3 / 2f * (cg - cb)
        val amt = kotlin.math.sqrt(x * x + y * y)
        var hue = Math.toDegrees(kotlin.math.atan2(y, x).toDouble()).toFloat()
        if (hue < 0f) hue += 360f
        return floatArrayOf(if (amt < 1e-6f) 0f else hue, amt, lum)
    }

    /** ColorTune values from RGB offsets (lift added, gamma = exponent-1, gain = multiplier-1). */
    fun colorTune(lift: FloatArray, gamma: FloatArray, gain: FloatArray): Map<String, Float> {
        val out = HashMap<String, Float>()
        for ((name, o) in listOf("lift" to lift, "gamma" to gamma, "gain" to gain)) {
            val w = fromRgb(o[0], o[1], o[2])
            out[name + "Hue"] = w[0]; out[name + "Amt"] = w[1]; out[name + "Lum"] = w[2]
        }
        return out
    }
}

enum class Easing(val label: String, val am: String) {
    LINEAR("Linear", "linear"),
    EASE_IN("Ease in", "easeIn"),
    EASE_OUT("Ease out", "easeOut"),
    EASE_IN_OUT("Ease in/out", "easeInOut"),
    STEP("Step", "step");

    fun apply(x: Float): Float = when (this) {
        LINEAR -> x
        EASE_IN -> x * x * x
        EASE_OUT -> 1 - (1 - x) * (1 - x) * (1 - x)
        EASE_IN_OUT -> if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2
        STEP -> 0f
    }

    companion object {
        fun parse(s: String?): Easing = entries.firstOrNull { it.am.equals(s, true) || it.name.equals(s, true) } ?: LINEAR
    }
}

/** Keyframe at [t] seconds. [easing] controls interpolation towards the next keyframe. */
data class Keyframe(val t: Float, val v: Float, val easing: Easing = Easing.LINEAR)

fun List<Keyframe>.valueAt(t: Float): Float {
    if (isEmpty()) return 0f
    val s = sortedBy { it.t }
    if (t <= s.first().t) return s.first().v
    if (t >= s.last().t) return s.last().v
    for (i in 0 until s.size - 1) {
        val a = s[i]; val b = s[i + 1]
        if (t >= a.t && t <= b.t) {
            val span = (b.t - a.t).takeIf { it > 0f } ?: return b.v
            val x = a.easing.apply((t - a.t) / span)
            return a.v + (b.v - a.v) * x
        }
    }
    return s.last().v
}

/** Blend modes. "verified" = observed in the real Alight Motion CC fixtures (README §4). */
enum class BlendMode(val label: String, val am: String, val verified: Boolean) {
    NORMAL("Normal", "normal", true),
    SCREEN("Screen", "screen", true),
    HARD_LIGHT("Hard Light", "hard-light", true),
    MULTIPLY("Multiply", "multiply", false),
    OVERLAY("Overlay", "overlay", true),
    SOFT_LIGHT("Soft Light", "soft-light", false),
    ADD("Add", "add", false),
    LIGHTEN("Lighten", "lighten", true),
    DARKEN("Darken", "darken", false),
    COLOR_DODGE("Color Dodge", "color-dodge", false),
    COLOR_BURN("Color Burn", "color-burn", false),
    DIFFERENCE("Difference", "difference", false);

    companion object {
        fun parse(s: String?): BlendMode? = entries.firstOrNull { it.am.equals(s, true) || it.name.equals(s, true) }
    }
}

fun newId(): String = UUID.randomUUID().toString().take(8)

/** An entry in the effect stack. Order is first-class data (README §5). */
sealed class StackItem {
    abstract val id: String
    abstract val enabled: Boolean
    abstract val title: String
    abstract fun withEnabled(e: Boolean): StackItem
    abstract fun duplicate(): StackItem
}

data class EffectItem(
    val type: EffectType,
    val values: Map<String, Float> = type.params.associate { it.key to it.default },
    val colors: Map<String, Int> = type.colors.associate { it.key to it.default },
    val keyframes: Map<String, List<Keyframe>> = emptyMap(),
    override val enabled: Boolean = true,
    override val id: String = newId(),
    /** Original AM <effect> node when imported; unknown properties inside it are preserved on export. */
    val source: XNode? = null,
    val smart: Boolean = false,
) : StackItem() {
    override val title get() = if (smart) "Smart · ${type.label}" else type.label
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId(), smart = false)
    fun v(key: String) = values[key] ?: type.param(key).default
    fun valueAt(key: String, t: Float): Float = keyframes[key]?.takeIf { it.isNotEmpty() }?.valueAt(t) ?: v(key)
    fun reset() = EffectItem(type, enabled = enabled, id = id, source = source)
    fun set(key: String, value: Float) = copy(values = values + (key to value))
}

/**
 * A CC layer header (how real Alight Motion CCs are built): a full-frame colour rectangle whose first
 * effect is `lift` with [fill]. fill 0 = pure adjustment layer, fill 1 = solid colour overlay.
 * Every effect after this header (until the next header) belongs to this layer; the layer's result is
 * composited over the layers below with [blend] at [opacity].
 */
data class OverlayItem(
    val color: Int = 0xFF658CB3.toInt(),
    val opacity: Float = 0.66f,
    val blend: BlendMode = BlendMode.HARD_LIGHT,
    val fill: Float = 1f,
    val liftLocal: Boolean = false,
    override val enabled: Boolean = true,
    override val id: String = newId(),
    val source: XNode? = null,
    val label: String? = null,
) : StackItem() {
    override val title get() = (if (fill <= 0f) "Layer" else "Colour layer") + " · ${blend.label} · ${(opacity * 100).toInt()}%"
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId())

    companion object {
        fun adjustment(id: String = newId()) = OverlayItem(0xFFFFFFFF.toInt(), 1f, BlendMode.NORMAL, fill = 0f, id = id)
    }
}

/** Vignette (README §15). Exported as a shape layer whose AM encoding is experimental. */
data class VignetteItem(
    val amount: Float = 0.6f,
    val softness: Float = 0.45f,
    val size: Float = 0.75f,
    val roundness: Float = 0.6f,
    override val enabled: Boolean = true,
    override val id: String = newId(),
) : StackItem() {
    override val title get() = "Vignette"
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId())
}

/** An imported effect CC Forge can't edit (README §25). [enabled] = preserve on export. */
data class RawEffectItem(
    val node: XNode,
    override val enabled: Boolean = true,
    override val id: String = newId(),
) : StackItem() {
    val effectId get() = node.attrs["id"] ?: node.name
    override val title get() = "Unsupported · ${effectId.substringAfterLast('.')}"
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId(), node = node.deepCopy())
}

/** An imported layer that isn't a grade/overlay (text, media, groups…). Preserved verbatim. */
data class RawLayerItem(
    val node: XNode,
    override val enabled: Boolean = true,
    override val id: String = newId(),
) : StackItem() {
    override val title get() = "Preserved layer · <${node.name}> ${node.attrs["label"] ?: ""}".trim()
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId(), node = node.deepCopy())
}

/** A .cube LUT: rendered exactly in preview only; never exported (README §14). */
data class LutItem(
    val name: String,
    val size: Int,
    val data: FloatArray,
    val strength: Float = 1f,
    override val enabled: Boolean = true,
    override val id: String = newId(),
) : StackItem() {
    override val title get() = "LUT (preview only) · $name"
    override fun withEnabled(e: Boolean) = copy(enabled = e)
    override fun duplicate() = copy(id = newId())
    override fun equals(other: Any?) = other is LutItem && other.id == id && other.enabled == enabled && other.strength == strength
    override fun hashCode() = id.hashCode() * 31 + enabled.hashCode() + strength.hashCode()
}

data class Canvas(val width: Int = 1920, val height: Int = 1080, val fps: Int = 30) {
    val label get() = "${width}×$height · $fps fps"
}

val CANVAS_PRESETS = listOf(
    "1080p · 30" to Canvas(1920, 1080, 30),
    "1080p · 60" to Canvas(1920, 1080, 60),
    "1440p · 60" to Canvas(2560, 1440, 60),
    "4K · 30" to Canvas(3840, 2160, 30),
    "4K · 60" to Canvas(3840, 2160, 60),
)

/** High-level grading intents (README §30–31). Values 0..1. */
data class SmartControls(
    val darkness: Float = 0f,
    val cinematic: Float = 0f,
    val vibrance: Float = 0f,
    val cold: Float = 0f,
    val warm: Float = 0f,
    val moody: Float = 0f,
    val crisp: Float = 0f,
    val soft: Float = 0f,
    val protectHighlights: Boolean = true,
) {
    val isZero get() = listOf(darkness, cinematic, vibrance, cold, warm, moody, crisp, soft).all { it == 0f }
}

/** The native CC Forge document (README §20). Alight Motion XML is only an export target. */
data class CCProject(
    val name: String = "Untitled CC",
    val version: String = "1.0",
    val author: String = "CC Forge",
    val category: String = "Custom",
    val created: Long = System.currentTimeMillis(),
    val modified: Long = System.currentTimeMillis(),
    val canvas: Canvas = Canvas(),
    val durationMs: Long = 5000,
    val startMs: Long = 0,
    val endMs: Long = 5000,
    val stack: List<StackItem> = emptyList(),
    val smart: SmartControls = SmartControls(),
    /** Root <scene> attributes from an imported XML (preserved on export). */
    val sceneAttrs: Map<String, String> = emptyMap(),
    /** A layer node from an imported XML, used as the template for generated layers. */
    val layerShell: XNode? = null,
)
