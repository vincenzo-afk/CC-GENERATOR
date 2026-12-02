package com.ccforge.app.engine

import com.ccforge.app.model.*
import kotlin.random.Random

/**
 * High-level grading intents → low-level effects (README §30–31). Deterministic, rule based.
 * The result is appended to the stack as "Smart" effects and can be baked into normal effects.
 */
object Smart {
    fun build(s: SmartControls): List<StackItem> {
        if (s.isZero) return emptyList()
        val d = s.darkness; val c = s.cinematic; val v = s.vibrance; val m = s.moody
        val k = s.crisp; val so = s.soft; val temp = (s.warm - s.cold) * 14f
        val out = mutableListOf<StackItem>()

        val exposure = -0.8f * d - 0.25f * m
        val gamma = 1f - 0.25f * d
        if (exposure != 0f || gamma != 1f) out += smart(EffectType.EXPOSURE, "exposure" to exposure, "gamma" to gamma, "offset" to 0f)

        val contrast = 0.2f * d + 0.22f * c + 0.15f * m + 0.08f * k - 0.18f * so
        val brightness = if (s.protectHighlights) 0f else -0.2f * d
        if (contrast != 0f || brightness != 0f) out += smart(EffectType.BRIGHT_CONTRAST, "brightness" to brightness, "contrast" to contrast)

        // Highlight protection: darken shadows & mids, partially restore highlights.
        val shadows = -0.5f * d - 0.15f * m + 0.1f * so
        val highlights = (if (s.protectHighlights) 0.35f * d else 0f) - 0.2f * so
        if (shadows != 0f || highlights != 0f) out += smart(EffectType.HIGHLIGHT_SHADOW, "highlights" to highlights, "shadows" to shadows)

        if (c > 0f || m > 0f || so > 0f) out += EffectItem(
            EffectType.COLOR_TUNE,
            Wheel.colorTune(
                floatArrayOf(0.03f * so, 0.02f * c + 0.03f * so, 0.05f * c + 0.04f * m + 0.03f * so),
                FloatArray(3),
                floatArrayOf(0.08f * c, 0.02f * c, -0.04f * c),
            ),
            smart = true, id = "smart-COLOR_TUNE",
        )
        if (temp != 0f) out += smart(EffectType.TEMPERATURE, "temperature" to temp, "strength" to 1f)

        val sat = 0.15f * v - 0.15f * c - 0.25f * m
        val vib = 0.6f * v
        if (sat != 0f || vib != 0f) out += smart(EffectType.SAT_VIB, "saturation" to sat, "vibrance" to vib)

        if (k > 0f) out += smart(EffectType.SHARPEN, "strength" to 1.5f * k, "radius" to 1f)
        if (so > 0.3f) out += smart(EffectType.GAUSSIAN_BLUR, "strength" to (so - 0.3f) * 0.6f)
        // Smart effects live on their own 100% adjustment layer.
        return if (out.isEmpty()) out else listOf(OverlayItem.adjustment("smart-layer")) + out
    }

    private fun smart(t: EffectType, vararg p: Pair<String, Float>) =
        EffectItem(t, t.params.associate { it.key to it.default } + p.toMap(), smart = true, id = "smart-${t.name}")
}

/** Constrained preset variations (README §7). */
object Randomizer {
    private fun spread(key: String) = when {
        key == "contrast" -> 0.10f
        key == "saturation" -> 0.08f
        key == "temperature" -> 0.12f
        key == "shadows" -> 0.10f
        else -> 0.04f
    }

    fun variations(base: List<StackItem>, baseName: String, count: Int, seed: Long): List<Pair<String, List<StackItem>>> {
        val rnd = Random(seed)
        return (1..count).map { n ->
            val stack = base.map { item ->
                when (item) {
                    is EffectItem -> item.copy(id = newId(), values = item.type.params.associate { d ->
                        val range = d.max - d.min
                        d.key to (item.v(d.key) + (rnd.nextFloat() * 2 - 1) * spread(d.key) * range * 0.5f).coerceIn(d.min, d.max)
                    })
                    is OverlayItem -> item.copy(id = newId(), opacity = (item.opacity + (rnd.nextFloat() * 2 - 1) * 0.05f).coerceIn(0f, 1f))
                    else -> item.duplicate()
                }
            }
            "$baseName #%03d".format(n) to stack
        }
    }
}

data class Preset(val name: String, val category: String, val stack: List<StackItem>)

/** Built-in presets (README §6). Each is a reproducible configuration, not a fake filter. */
object Presets {
    private class B {
        val items = mutableListOf<StackItem>()
        fun exposure(e: Float, g: Float = 1f, o: Float = 0f) = add(EffectType.EXPOSURE, "exposure" to e, "gamma" to g, "offset" to o)
        fun bc(b: Float, c: Float) = add(EffectType.BRIGHT_CONTRAST, "brightness" to b, "contrast" to c)
        fun sat(s: Float, v: Float = 0f) = add(EffectType.SAT_VIB, "saturation" to s, "vibrance" to v)
        fun temp(t: Float, s: Float = 1f) = add(EffectType.TEMPERATURE, "temperature" to t * 20f, "strength" to s)
        fun hs(h: Float, s: Float) = add(EffectType.HIGHLIGHT_SHADOW, "highlights" to h, "shadows" to s)
        fun sharpen(s: Float, r: Float = 1f) = add(EffectType.SHARPEN, "strength" to s, "radius" to r)
        fun blur(s: Float) = add(EffectType.GAUSSIAN_BLUR, "strength" to s)
        /** lift = RGB offsets, gamma/gain = RGB multipliers; converted to AM colour wheels. */
        fun tune(lift: Triple<Float, Float, Float> = Triple(0f, 0f, 0f), gamma: Triple<Float, Float, Float> = Triple(1f, 1f, 1f), gain: Triple<Float, Float, Float> = Triple(1f, 1f, 1f)) {
            items += EffectItem(
                EffectType.COLOR_TUNE, Wheel.colorTune(
                    floatArrayOf(lift.first, lift.second, lift.third),
                    floatArrayOf(gamma.first - 1f, gamma.second - 1f, gamma.third - 1f),
                    floatArrayOf(gain.first - 1f, gain.second - 1f, gain.third - 1f),
                )
            )
        }
        fun overlay(color: Long, op: Float, blend: BlendMode) { items += OverlayItem(color.toInt(), op, blend, fill = 1f) }
        fun vignette(a: Float) { items += VignetteItem(amount = a) }
        private fun add(t: EffectType, vararg p: Pair<String, Float>) {
            items += EffectItem(t, t.params.associate { it.key to it.default } + p.toMap())
        }
    }

    /** Grade effects first (implicit adjustment layer), then colour layers / vignette on top. */
    private fun p(name: String, cat: String, f: B.() -> Unit) =
        Preset(name, cat, B().apply(f).items.sortedBy { if (it is EffectItem) 0 else 1 })

    val all: List<Preset> = listOf(
        // Dark
        p("Dark Cinematic", "Dark") { exposure(-0.45f, 0.9f); bc(-0.08f, 0.25f); hs(0.15f, -0.35f); tune(Triple(0f, 0.02f, 0.05f), gain = Triple(1.06f, 1f, 0.95f)); sat(-0.15f, 0.1f); sharpen(0.4f) },
        p("Deep Blacks", "Dark") { exposure(-0.2f, 0.85f); bc(-0.05f, 0.35f); hs(0.1f, -0.6f); sat(0.05f) },
        p("Dark Anime", "Dark") { exposure(-0.35f, 0.9f); bc(-0.12f, 0.3f); hs(0.2f, -0.4f); temp(-0.25f); sat(0.1f, 0.25f); overlay(0xFF2B2250, 0.25f, BlendMode.SCREEN); sharpen(0.8f) },
        p("Moody", "Dark") { exposure(-0.3f); bc(0f, 0.18f); sat(-0.3f); tune(Triple(0f, 0.01f, 0.04f)); hs(-0.1f, -0.2f) },
        p("Night", "Dark") { exposure(-0.7f, 0.85f); temp(-0.55f); bc(0f, 0.2f); sat(-0.2f); overlay(0xFF14234A, 0.35f, BlendMode.SCREEN) },
        p("Cold Dark", "Dark") { exposure(-0.5f, 0.9f); temp(-0.6f); bc(-0.05f, 0.25f); hs(0.1f, -0.4f); sat(-0.1f) },
        // Anime
        p("Anime Cinematic", "Anime") { exposure(-0.1f); bc(-0.05f, 0.2f); tune(Triple(0f, 0.02f, 0.04f), gain = Triple(1.05f, 1.02f, 0.97f)); sat(0.15f, 0.3f); sharpen(1.2f); vignette(0.35f) },
        p("Anime Dark", "Anime") { exposure(-0.4f, 0.9f); bc(-0.28f, 0.27f); temp(-0.2f); sat(0.1f, 0.2f); overlay(0xFF658CB3, 0.66f, BlendMode.HARD_LIGHT); sharpen(1.5f) },
        p("Vibrant Anime", "Anime") { bc(0.02f, 0.22f); sat(0.35f, 0.5f); hs(-0.1f, 0.1f); sharpen(1.0f) },
        p("Soft Anime", "Anime") { exposure(0.1f, 1.1f); bc(0.03f, -0.12f); tune(Triple(0.03f, 0.03f, 0.05f)); sat(0.05f, 0.2f); blur(0.4f) },
        p("Blue Anime", "Anime") { temp(-0.45f); tune(Triple(0f, 0.02f, 0.06f), gain = Triple(0.95f, 1f, 1.08f)); bc(-0.05f, 0.2f); sat(0.1f, 0.25f); overlay(0xFF3D6FD1, 0.2f, BlendMode.SCREEN) },
        p("Red/Purple Anime", "Anime") { tune(Triple(0.03f, 0f, 0.05f), gain = Triple(1.1f, 0.94f, 1.05f)); bc(-0.08f, 0.25f); sat(0.2f, 0.3f); overlay(0xFF7A2B7E, 0.3f, BlendMode.SCREEN) },
        // Cinematic
        p("Teal & Orange", "Cinematic") { bc(0f, 0.2f); tune(Triple(0f, 0.03f, 0.06f), gain = Triple(1.1f, 1.02f, 0.9f)); sat(0.05f, 0.15f); hs(-0.1f, -0.15f) },
        p("Cold Cinematic", "Cinematic") { exposure(-0.15f); temp(-0.4f); bc(0f, 0.22f); sat(-0.15f); tune(Triple(0f, 0.01f, 0.04f)) },
        p("Warm Cinematic", "Cinematic") { temp(0.4f); bc(0f, 0.18f); tune(gain = Triple(1.06f, 1.01f, 0.94f)); sat(-0.05f, 0.15f) },
        p("Filmic", "Cinematic") { exposure(0f, 0.95f); bc(0f, 0.12f); hs(-0.25f, 0.1f); tune(Triple(0.02f, 0.02f, 0.03f), gain = Triple(1.02f, 1f, 0.97f)); sat(-0.1f, 0.1f); vignette(0.3f) },
        p("Desaturated Film", "Cinematic") { bc(0f, 0.15f); sat(-0.5f); tune(Triple(0.03f, 0.03f, 0.03f)); hs(-0.15f, 0f) },
        p("High Contrast", "Cinematic") { bc(-0.03f, 0.5f); hs(0.1f, -0.25f); sat(0.08f); sharpen(0.8f) },
        // Social / editing
        p("AMV", "Social") { bc(-0.1f, 0.35f); sat(0.25f, 0.4f); hs(0.15f, -0.3f); sharpen(1.5f); overlay(0xFF4B2E83, 0.25f, BlendMode.SCREEN) },
        p("Velocity Edit", "Social") { exposure(-0.15f); bc(-0.05f, 0.4f); sat(0.2f, 0.3f); sharpen(2f) },
        p("Dark Edit", "Social") { exposure(-0.6f, 0.85f); bc(-0.1f, 0.35f); hs(0.25f, -0.5f); sat(-0.1f, 0.2f); sharpen(1f) },
        p("Phonk", "Social") { exposure(-0.4f); bc(-0.1f, 0.45f); tune(Triple(0.04f, 0f, 0.06f), gain = Triple(1.12f, 0.92f, 1.05f)); sat(0.2f); overlay(0xFF8E1C3D, 0.3f, BlendMode.HARD_LIGHT); sharpen(1.5f) },
        p("Dramatic", "Social") { exposure(-0.25f); bc(-0.05f, 0.4f); hs(0.2f, -0.45f); sat(-0.2f, 0.15f); vignette(0.5f) },
        p("Moody Edit", "Social") { exposure(-0.3f); sat(-0.35f, 0.1f); tune(Triple(0f, 0.02f, 0.05f)); bc(0f, 0.2f) },
        p("Neon", "Social") { exposure(-0.3f); bc(-0.05f, 0.3f); sat(0.45f, 0.5f); tune(gain = Triple(1.08f, 0.95f, 1.12f)); overlay(0xFF00E5FF, 0.12f, BlendMode.SCREEN) },
    )

    val categories = listOf("All", "Dark", "Anime", "Cinematic", "Social")
}
