package com.ccforge.app.engine

import com.ccforge.app.model.*
import kotlin.math.*

/** .cube LUT parsing, exact preview, and approximation into an AM-compatible stack (README §14). */
object Lut {
    fun parseCube(name: String, text: String): LutItem {
        var size = 0
        var dmin = floatArrayOf(0f, 0f, 0f); var dmax = floatArrayOf(1f, 1f, 1f)
        val vals = ArrayList<Float>()
        for (line in text.lineSequence()) {
            val l = line.trim()
            if (l.isEmpty() || l.startsWith("#")) continue
            val parts = l.split(Regex("\\s+"))
            when (parts[0].uppercase()) {
                "TITLE" -> Unit
                "LUT_1D_SIZE" -> throw IllegalArgumentException("1D LUTs are not supported, only 3D .cube")
                "LUT_3D_SIZE" -> size = parts[1].toInt()
                "DOMAIN_MIN" -> dmin = parts.drop(1).map { it.toFloat() }.toFloatArray()
                "DOMAIN_MAX" -> dmax = parts.drop(1).map { it.toFloat() }.toFloatArray()
                else -> if (parts.size >= 3) parts.take(3).forEach { vals += it.toFloat() }
            }
        }
        require(size in 2..129) { "Missing or invalid LUT_3D_SIZE" }
        require(vals.size == size * size * size * 3) { "Expected ${size * size * size} entries, found ${vals.size / 3}" }
        require(dmin.all { it == 0f } && dmax.all { it == 1f }) { "Only 0..1 domains are supported" }
        return LutItem(name, size, vals.toFloatArray())
    }

    fun sample(l: LutItem, r: Float, g: Float, b: Float, out: FloatArray) {
        val n = l.size - 1
        val x = r.coerceIn(0f, 1f) * n; val y = g.coerceIn(0f, 1f) * n; val z = b.coerceIn(0f, 1f) * n
        val x0 = x.toInt().coerceAtMost(n - 1); val y0 = y.toInt().coerceAtMost(n - 1); val z0 = z.toInt().coerceAtMost(n - 1)
        val fx = x - x0; val fy = y - y0; val fz = z - z0
        for (c in 0..2) {
            fun at(i: Int, j: Int, k: Int) = l.data[((k * l.size + j) * l.size + i) * 3 + c] // red fastest
            val c00 = at(x0, y0, z0) * (1 - fx) + at(x0 + 1, y0, z0) * fx
            val c10 = at(x0, y0 + 1, z0) * (1 - fx) + at(x0 + 1, y0 + 1, z0) * fx
            val c01 = at(x0, y0, z0 + 1) * (1 - fx) + at(x0 + 1, y0, z0 + 1) * fx
            val c11 = at(x0, y0 + 1, z0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1, z0 + 1) * fx
            out[c] = (c00 * (1 - fy) + c10 * fy) * (1 - fz) + (c01 * (1 - fy) + c11 * fy) * fz
        }
    }

    fun apply(im: Img, l: LutItem) {
        val o = FloatArray(3)
        for (i in im.r.indices) {
            sample(l, im.r[i], im.g[i], im.b[i], o)
            im.r[i] += (o[0] - im.r[i]) * l.strength
            im.g[i] += (o[1] - im.g[i]) * l.strength
            im.b[i] += (o[2] - im.b[i]) * l.strength
        }
    }

    data class Approximation(val stack: List<StackItem>, val rmsError: Float)

    /** Fit ColorTune lift/gamma/gain per channel + saturation to the LUT. Always approximate. */
    fun approximate(l: LutItem): Approximation {
        val o = FloatArray(3)
        val ramp = (0..16).map { it / 16f }
        val target = Array(3) { FloatArray(ramp.size) }
        ramp.forEachIndexed { i, v -> sample(l, v, v, v, o); for (c in 0..2) target[c][i] = o[c] }
        val lift = FloatArray(3); val gamma = FloatArray(3) { 1f }; val gain = FloatArray(3) { 1f }
        for (c in 0..2) {
            var best = Float.MAX_VALUE
            for (li in -12..12) for (ga in 0..24) for (gi in 0..24) {
                val L = li * 0.025f; val G = 0.4f + ga * 0.075f; val K = 0.5f + gi * 0.0625f
                var err = 0f
                for (i in ramp.indices) {
                    val x = ramp[i]
                    val y = (K * (x + L * (1 - x))).coerceIn(0f, 1f).let { if (it <= 0f) 0f else it.pow(1f / G) }
                    err += (y - target[c][i]).pow(2)
                }
                if (err < best) { best = err; lift[c] = L; gamma[c] = G; gain[c] = K }
            }
        }
        val tune = EffectItem(
            EffectType.COLOR_TUNE,
            Wheel.colorTune(lift, FloatArray(3) { gamma[it] - 1f }, FloatArray(3) { gain[it] - 1f }),
        )
        // Saturation: compare chroma of saturated test colours through LUT vs through the fitted tune.
        val test = Renderer.testImage(96, 54)
        val viaLut = test.copy().also { apply(it, l.copy(strength = 1f)) }
        val viaTune = test.copy().also { Renderer.applyEffect(it, tune, 0f, 1f) }
        val satRatio = (Stats.of(viaLut).meanSat / Stats.of(viaTune).meanSat.coerceAtLeast(1e-3f)).coerceIn(0f, 2f)
        val sat = EffectItem(EffectType.SAT_VIB, mapOf("saturation" to (satRatio - 1f).coerceIn(-1f, 1f), "vibrance" to 0f))
        val stack = listOf(tune, sat)
        val approx = Renderer.render(test, stack, 0f, 96)
        var e = 0f
        for (i in approx.r.indices) e += (approx.r[i] - viaLut.r[i]).pow(2) + (approx.g[i] - viaLut.g[i]).pow(2) + (approx.b[i] - viaLut.b[i]).pow(2)
        return Approximation(stack, sqrt(e / (approx.r.size * 3)))
    }
}

/** Image statistics used by reference matching and sanity checks. */
data class Stats(
    val meanL: Float, val stdL: Float, val p5: Float, val p95: Float,
    val meanR: Float, val meanG: Float, val meanB: Float, val meanSat: Float,
    val black: Float, val white: Float,
) {
    companion object {
        fun of(im: Img): Stats {
            val n = im.r.size
            val hist = IntArray(256)
            var sl = 0.0; var sl2 = 0.0; var sr = 0.0; var sg = 0.0; var sb = 0.0; var ss = 0.0
            var black = 0; var white = 0
            for (i in 0 until n) {
                val r = im.r[i]; val g = im.g[i]; val b = im.b[i]
                val l = luma(r, g, b)
                sl += l; sl2 += l * l; sr += r; sg += g; sb += b
                ss += (max(r, max(g, b)) - min(r, min(g, b)))
                hist[(l.coerceIn(0f, 1f) * 255).toInt()]++
                if (l < 0.02f) black++; if (l > 0.98f) white++
            }
            fun pct(p: Float): Float {
                var acc = 0; val target = (n * p).toInt()
                for (i in 0..255) { acc += hist[i]; if (acc >= target) return i / 255f }
                return 1f
            }
            val m = (sl / n).toFloat()
            return Stats(
                m, sqrt(max(0.0, sl2 / n - m * m)).toFloat(), pct(0.05f), pct(0.95f),
                (sr / n).toFloat(), (sg / n).toFloat(), (sb / n).toFloat(), (ss / n).toFloat(),
                black / n.toFloat(), white / n.toFloat(),
            )
        }
    }
}

object Analysis {
    /** 256-bin histograms: R, G, B, Luma. */
    fun histogram(im: Img): Array<IntArray> {
        val h = Array(4) { IntArray(256) }
        for (i in im.r.indices) {
            h[0][(im.r[i] * 255).toInt().coerceIn(0, 255)]++
            h[1][(im.g[i] * 255).toInt().coerceIn(0, 255)]++
            h[2][(im.b[i] * 255).toInt().coerceIn(0, 255)]++
            h[3][(luma(im.r[i], im.g[i], im.b[i]) * 255).toInt().coerceIn(0, 255)]++
        }
        return h
    }

    /** Luma waveform as ARGB pixels (w × 128). */
    fun waveform(im: Img, w: Int = 256): IntArray = scope(w, 128) { acc ->
        for (y in 0 until im.h step max(1, im.h / 96)) for (x in 0 until im.w) {
            val i = y * im.w + x
            val l = luma(im.r[i], im.g[i], im.b[i])
            acc(x * w / im.w, 127 - (l * 127).toInt().coerceIn(0, 127), 3, 0xFFFFFF)
        }
    }

    /** RGB parade: three waveforms side by side. */
    fun parade(im: Img, w: Int = 384): IntArray = scope(w, 128) { acc ->
        val third = w / 3
        val chans = arrayOf(im.r to 0xFF4040, im.g to 0x40FF40, im.b to 0x4080FF)
        for (y in 0 until im.h step max(1, im.h / 96)) for (x in 0 until im.w) {
            val i = y * im.w + x
            chans.forEachIndexed { c, (arr, col) ->
                acc(c * third + x * third / im.w, 127 - (arr[i] * 127).toInt().coerceIn(0, 127), 3, col)
            }
        }
    }

    /** Vectorscope (Cb/Cr plane) 200×200 with skin-tone line. */
    fun vectorscope(im: Img): IntArray {
        val s = 200
        val px = scope(s, s) { acc ->
            for (i in im.r.indices step max(1, im.r.size / 40000)) {
                val r = im.r[i]; val g = im.g[i]; val b = im.b[i]
                val cb = -0.1146f * r - 0.3854f * g + 0.5f * b
                val cr = 0.5f * r - 0.4542f * g - 0.0458f * b
                acc((s / 2 + cb * s * 0.9f).toInt(), (s / 2 - cr * s * 0.9f).toInt(), 6, 0xFFFFFF)
            }
        }
        // skin-tone indicator line (~123°)
        val a = Math.toRadians(123.0)
        for (k in 0 until s / 2) {
            val x = (s / 2 + cos(a) * k).toInt(); val y = (s / 2 - sin(a) * k).toInt()
            if (x in 0 until s && y in 0 until s) px[y * s + x] = 0xFFE0A060.toInt()
        }
        return px
    }

    private inline fun scope(w: Int, h: Int, fill: ((Int, Int, Int, Int) -> Unit) -> Unit): IntArray {
        val acc = Array(3) { IntArray(w * h) }
        fill { x, y, inc, col ->
            if (x in 0 until w && y in 0 until h) {
                val i = y * w + x
                if ((col shr 16) and 0xFF > 0) acc[0][i] += inc
                if ((col shr 8) and 0xFF > 0) acc[1][i] += inc
                if (col and 0xFF > 0) acc[2][i] += inc
            }
        }
        return IntArray(w * h) { i ->
            val r = min(255, acc[0][i] * 8); val g = min(255, acc[1][i] * 8); val b = min(255, acc[2][i] * 8)
            val grid = if ((i / w) % 32 == 0) 0x1A else 0
            (0xFF shl 24) or (max(r, grid) shl 16) or (max(g, grid) shl 8) or max(b, grid)
        }
    }

    /**
     * Reference-based CC (README §11): deterministic statistical matching — no AI. Approximates the
     * colour grade only (not lighting, compositing, masks or object-specific grading).
     */
    fun matchReference(source: Img, reference: Img): List<StackItem> {
        val s = Stats.of(source); val r = Stats.of(reference)
        val exposure = (ln(r.meanL.coerceAtLeast(0.02f) / s.meanL.coerceAtLeast(0.02f)) / ln(2f)).coerceIn(-1.5f, 1.5f) * 0.6f
        val contrast = (r.stdL / s.stdL.coerceAtLeast(0.01f) - 1f).coerceIn(-0.6f, 0.6f)
        val sat = (r.meanSat / s.meanSat.coerceAtLeast(0.01f) - 1f).coerceIn(-0.9f, 0.9f)
        fun ratio(rc: Float, rl: Float, sc: Float, sl: Float) = ((rc / rl.coerceAtLeast(0.01f)) / (sc / sl.coerceAtLeast(0.01f)).coerceAtLeast(0.01f)).coerceIn(0.6f, 1.6f)
        val gR = ratio(r.meanR, r.meanL, s.meanR, s.meanL)
        val gG = ratio(r.meanG, r.meanL, s.meanG, s.meanL)
        val gB = ratio(r.meanB, r.meanL, s.meanB, s.meanL)
        val norm = luma(gR, gG, gB)
        val shadows = ((r.p5 - s.p5) * 2f).coerceIn(-0.8f, 0.8f)
        val highlights = ((r.p95 - s.p95) * 2f).coerceIn(-0.8f, 0.8f)
        return listOf(
            EffectItem(EffectType.EXPOSURE, mapOf("exposure" to exposure, "gamma" to 1f, "offset" to 0f)),
            EffectItem(EffectType.BRIGHT_CONTRAST, mapOf("brightness" to 0f, "contrast" to contrast)),
            EffectItem(EffectType.HIGHLIGHT_SHADOW, mapOf("highlights" to highlights, "shadows" to shadows)),
            EffectItem(
                EffectType.COLOR_TUNE,
                Wheel.colorTune(FloatArray(3), FloatArray(3), floatArrayOf(gR / norm - 1f, gG / norm - 1f, gB / norm - 1f)),
            ),
            EffectItem(EffectType.SAT_VIB, mapOf("saturation" to sat, "vibrance" to 0f)),
        )
    }

    /** Rendering sanity checks on the golden test image (README §43). */
    fun sanity(stack: List<StackItem>, refWidth: Int): List<String> {
        val out = Renderer.render(Renderer.testImage(160, 90), stack, 0f, refWidth)
        val s = Stats.of(out)
        val w = mutableListOf<String>()
        if (s.black > 0.97f) w += "Output is almost completely black"
        if (s.white > 0.97f) w += "Output is almost completely white"
        if (s.black + s.white > 0.5f) w += "Extreme clipping: ${((s.black + s.white) * 100).toInt()}% of pixels clipped"
        if (s.meanSat > 0.8f) w += "Severe saturation"
        return w
    }
}
