package com.ccforge.app.engine

import com.ccforge.app.model.*
import kotlin.math.*

/** Planar float RGB image, values nominally 0..1. */
class Img(val w: Int, val h: Int, val r: FloatArray = FloatArray(w * h), val g: FloatArray = FloatArray(w * h), val b: FloatArray = FloatArray(w * h)) {
    fun copy() = Img(w, h, r.copyOf(), g.copyOf(), b.copyOf())

    fun toArgb(): IntArray = IntArray(w * h) { i ->
        (0xFF shl 24) or (q(r[i]) shl 16) or (q(g[i]) shl 8) or q(b[i])
    }

    companion object {
        private fun q(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        fun fromArgb(px: IntArray, w: Int, h: Int): Img {
            val im = Img(w, h)
            for (i in px.indices) {
                val c = px[i]
                im.r[i] = ((c shr 16) and 0xFF) / 255f
                im.g[i] = ((c shr 8) and 0xFF) / 255f
                im.b[i] = (c and 0xFF) / 255f
            }
            return im
        }
    }
}

fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

/**
 * Deterministic CPU implementation of every exportable effect, applied in stack order. It is an
 * approximation of Alight Motion's rendering, used for preview, thumbnails, scopes and sanity tests.
 * [refWidth] is the canvas width the stack was authored for, so spatial radii scale correctly.
 */
object Renderer {
    /**
     * Layer-aware render matching the real AM CC structure: each layer header (OverlayItem) starts a new
     * layer = below lerped toward its fill colour by `fill`; following effects process it; the result is
     * composited over `below` with the layer's blend mode and opacity. Effects before any header form an
     * implicit 100% normal adjustment layer.
     */
    fun render(src: Img, stack: List<StackItem>, timeSec: Float, refWidth: Int): Img {
        val scale = src.w.toFloat() / refWidth.coerceAtLeast(1)
        var below = src
        var header: OverlayItem? = null
        var cur = src.copy()
        fun finish() {
            val h = header
            below = if (h == null || (h.blend == BlendMode.NORMAL && h.opacity >= 1f)) cur else composite(below, cur, h)
            header = null
            cur = below.copy()
        }
        for (item in stack) {
            if (!item.enabled) continue
            when (item) {
                is OverlayItem -> {
                    finish()
                    header = item
                    val a = item.fill * (((item.color ushr 24) and 0xFF) / 255f)
                    if (a > 0f) {
                        val cr = ((item.color shr 16) and 0xFF) / 255f; val cg = ((item.color shr 8) and 0xFF) / 255f; val cb = (item.color and 0xFF) / 255f
                        for (i in cur.r.indices) { cur.r[i] += (cr - cur.r[i]) * a; cur.g[i] += (cg - cur.g[i]) * a; cur.b[i] += (cb - cur.b[i]) * a }
                    }
                }
                is EffectItem -> applyEffect(cur, item, timeSec, scale)
                is LutItem -> Lut.apply(cur, item)
                is VignetteItem -> { finish(); vignette(cur, item); below = cur; cur = below.copy() }
                is RawLayerItem -> finish()
                is RawEffectItem -> Unit // not previewable
            }
        }
        finish()
        return below
    }

    private fun composite(below: Img, top: Img, h: OverlayItem): Img {
        val out = Img(below.w, below.h)
        val op = h.opacity
        for (i in out.r.indices) {
            out.r[i] = (below.r[i] + (blend(h.blend, below.r[i], top.r[i]) - below.r[i]) * op).coerceIn(0f, 1f)
            out.g[i] = (below.g[i] + (blend(h.blend, below.g[i], top.g[i]) - below.g[i]) * op).coerceIn(0f, 1f)
            out.b[i] = (below.b[i] + (blend(h.blend, below.b[i], top.b[i]) - below.b[i]) * op).coerceIn(0f, 1f)
        }
        return out
    }

    private inline fun perPixel(im: Img, f: (FloatArray) -> Unit) {
        val c = FloatArray(3)
        for (i in 0 until im.w * im.h) {
            c[0] = im.r[i]; c[1] = im.g[i]; c[2] = im.b[i]
            f(c)
            im.r[i] = c[0].coerceIn(0f, 1f); im.g[i] = c[1].coerceIn(0f, 1f); im.b[i] = c[2].coerceIn(0f, 1f)
        }
    }

    private fun pg(x: Float, gamma: Float) = if (x <= 0f) 0f else x.pow(1f / gamma.coerceAtLeast(0.01f))

    fun applyEffect(im: Img, e: EffectItem, t: Float, scale: Float) {
        fun v(k: String) = e.valueAt(k, t)
        when (e.type) {
            EffectType.EXPOSURE -> {
                val m = 2f.pow(v("exposure")); val o = v("offset"); val gm = v("gamma")
                perPixel(im) { c -> for (k in 0..2) c[k] = pg(c[k] * m + o, gm) }
            }
            EffectType.BRIGHT_CONTRAST -> {
                val br = v("brightness"); val ct = 1f + v("contrast")
                perPixel(im) { c -> for (k in 0..2) c[k] = (c[k] - 0.5f) * ct + 0.5f + br }
            }
            EffectType.SAT_VIB -> {
                val s = 1f + v("saturation"); val vib = v("vibrance")
                perPixel(im) { c ->
                    val l = luma(c[0], c[1], c[2])
                    val sat = max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))
                    val f = s * (1f + vib * (1f - sat))
                    for (k in 0..2) c[k] = l + (c[k] - l) * f
                }
            }
            EffectType.TEMPERATURE -> {
                val tt = v("temperature") / 20f * v("strength")
                perPixel(im) { c -> c[0] *= 1f + 0.22f * tt; c[1] *= 1f + 0.04f * tt; c[2] *= 1f - 0.22f * tt }
            }
            EffectType.COLOR_TUNE -> {
                val lift = Wheel.toRgb(v("liftHue"), v("liftAmt"), v("liftLum"))
                val gam = Wheel.toRgb(v("gammaHue"), v("gammaAmt"), v("gammaLum"))
                val gain = Wheel.toRgb(v("gainHue"), v("gainAmt"), v("gainLum"))
                perPixel(im) { c -> for (k in 0..2) c[k] = pg((1f + gain[k]) * (c[k] + lift[k] * (1f - c[k])), 1f + gam[k]) }
            }
            EffectType.HIGHLIGHT_SHADOW -> {
                val hi = v("highlights"); val sh = v("shadows")
                perPixel(im) { c ->
                    val l = luma(c[0], c[1], c[2])
                    val ws = (1f - l) * (1f - l); val wh = l * l
                    val d = 0.5f * (sh * ws + hi * wh)
                    for (k in 0..2) c[k] += d
                }
            }
            EffectType.SHARPEN -> {
                val st = v("strength"); val rad = max(1, (v("radius") * scale * 2f).roundToInt())
                val bl = im.copy(); blur(bl, rad)
                for (i in im.r.indices) {
                    im.r[i] = (im.r[i] + st * (im.r[i] - bl.r[i])).coerceIn(0f, 1f)
                    im.g[i] = (im.g[i] + st * (im.g[i] - bl.g[i])).coerceIn(0f, 1f)
                    im.b[i] = (im.b[i] + st * (im.b[i] - bl.b[i])).coerceIn(0f, 1f)
                }
            }
            EffectType.GAUSSIAN_BLUR -> {
                val rad = (v("strength") * 0.01f * im.w).roundToInt()
                if (rad >= 1) blur(im, rad)
            }
            EffectType.COLORIZE -> {
                val t = Renderer.hsv(v("tintHue") / 60f, 1f, 1f)
                val tl = luma(t[0], t[1], t[2]).coerceAtLeast(0.05f); val s = v("tintAmt"); val lum = v("tintLum")
                perPixel(im) { c ->
                    val l = luma(c[0], c[1], c[2])
                    for (k in 0..2) c[k] += (l * t[k] / tl - c[k]) * s + lum
                }
            }
        }
    }

    fun blend(mode: BlendMode, a: Float, b: Float): Float = when (mode) {
        BlendMode.NORMAL -> b
        BlendMode.MULTIPLY -> a * b
        BlendMode.SCREEN -> 1 - (1 - a) * (1 - b)
        BlendMode.OVERLAY -> if (a < 0.5f) 2 * a * b else 1 - 2 * (1 - a) * (1 - b)
        BlendMode.HARD_LIGHT -> if (b < 0.5f) 2 * a * b else 1 - 2 * (1 - a) * (1 - b)
        BlendMode.SOFT_LIGHT -> (1 - 2 * b) * a * a + 2 * b * a
        BlendMode.ADD -> min(1f, a + b)
        BlendMode.LIGHTEN -> max(a, b)
        BlendMode.DARKEN -> min(a, b)
        BlendMode.COLOR_DODGE -> if (b >= 1f) 1f else min(1f, a / (1 - b))
        BlendMode.COLOR_BURN -> if (b <= 0f) 0f else max(0f, 1 - (1 - a) / b)
        BlendMode.DIFFERENCE -> abs(a - b)
    }

    private fun overlay(im: Img, o: OverlayItem) {
        val cr = ((o.color shr 16) and 0xFF) / 255f; val cg = ((o.color shr 8) and 0xFF) / 255f; val cb = (o.color and 0xFF) / 255f
        val op = o.opacity * (((o.color ushr 24) and 0xFF) / 255f)
        perPixel(im) { c ->
            c[0] += (blend(o.blend, c[0], cr) - c[0]) * op
            c[1] += (blend(o.blend, c[1], cg) - c[1]) * op
            c[2] += (blend(o.blend, c[2], cb) - c[2]) * op
        }
    }

    private fun vignette(im: Img, v: VignetteItem) {
        val p = 2f + v.roundness * 6f // superellipse exponent: 2 = ellipse, 8 ≈ rounded rect
        val inner = v.size; val outer = v.size + v.softness.coerceAtLeast(0.01f)
        for (y in 0 until im.h) for (x in 0 until im.w) {
            val nx = abs((x + 0.5f) / im.w * 2f - 1f); val ny = abs((y + 0.5f) / im.h * 2f - 1f)
            val d = (nx.pow(p) + ny.pow(p)).pow(1f / p)
            val m = ((d - inner) / (outer - inner)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            val f = 1f - v.amount * m
            val i = y * im.w + x
            im.r[i] *= f; im.g[i] *= f; im.b[i] *= f
        }
    }

    /** Three-pass box blur ≈ gaussian. */
    fun blur(im: Img, radius: Int) {
        val r = radius.coerceIn(1, max(im.w, im.h) / 2)
        val box = max(1, r / 2)
        val tmp = FloatArray(im.w * im.h)
        for (ch in arrayOf(im.r, im.g, im.b)) repeat(3) {
            boxH(ch, tmp, im.w, im.h, box); boxV(tmp, ch, im.w, im.h, box)
        }
    }

    private fun boxH(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1f
        for (y in 0 until h) {
            val o = y * w
            var acc = 0f
            for (k in -r..r) acc += src[o + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[o + x] = acc / n
                acc += src[o + (x + r + 1).coerceAtMost(w - 1)] - src[o + (x - r).coerceAtLeast(0)]
            }
        }
    }

    private fun boxV(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int) {
        val n = 2 * r + 1f
        for (x in 0 until w) {
            var acc = 0f
            for (k in -r..r) acc += src[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                dst[y * w + x] = acc / n
                acc += src[(y + r + 1).coerceAtMost(h - 1) * w + x] - src[(y - r).coerceAtLeast(0) * w + x]
            }
        }
    }

    /** Synthetic golden test image (README §44): gradients, primaries, skin tones, shadows/highlights. */
    fun testImage(w: Int = 480, h: Int = 270): Img {
        val im = Img(w, h)
        val patches = intArrayOf(0xC68B6E, 0xE0AC8A, 0x8D5A3C, 0x3A6EA5, 0x4F8F3A, 0xB8322F, 0xE3C74A, 0x6B3FA0, 0x2A2A35, 0xF2F2F0)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val fx = x / (w - 1f); val fy = y / (h - 1f)
            when {
                fy < 0.2f -> { im.r[i] = fx; im.g[i] = fx; im.b[i] = fx }
                fy < 0.55f -> {
                    val hue = fx * 6f; val sat = 1f - (fy - 0.2f) / 0.35f * 0.7f
                    val c = hsv(hue, sat, 0.9f); im.r[i] = c[0]; im.g[i] = c[1]; im.b[i] = c[2]
                }
                else -> {
                    val p = patches[(fx * patches.size).toInt().coerceAtMost(patches.size - 1)]
                    val shade = if (fy > 0.8f) 0.35f else 1f
                    im.r[i] = ((p shr 16) and 0xFF) / 255f * shade
                    im.g[i] = ((p shr 8) and 0xFF) / 255f * shade
                    im.b[i] = (p and 0xFF) / 255f * shade
                }
            }
        }
        return im
    }

    fun hsv(h6: Float, s: Float, v: Float): FloatArray {
        val h = ((h6 % 6f) + 6f) % 6f
        val c = v * s; val x = c * (1 - abs(h % 2 - 1)); val m = v - c
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return floatArrayOf(r + m, g + m, b + m)
    }
}
