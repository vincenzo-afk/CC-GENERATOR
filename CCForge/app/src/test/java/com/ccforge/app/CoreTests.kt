package com.ccforge.app

import com.ccforge.app.engine.*
import com.ccforge.app.format.CCForgeFormat
import com.ccforge.app.model.*
import com.ccforge.app.xml.*
import org.junit.Assert.*
import org.junit.Test

/** Golden-fixture round-trip + safety tests (README §23, §43, §45, §52). */
class CoreTests {
    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()
    private val FIXTURES = listOf("cc3.xml", "anime4k.xml")

    private fun load(xml: String) = AlightMotion.fixKeyframeTimes(AlightMotion.import(xml).project)

    /** Semantic signature of a scene: per top-level element, its blend/opacity/fill/effects/properties. */
    private fun sig(xml: String): List<String> = XmlParser.parse(xml).children.map { n ->
        if (n.name != "shape") return@map "${n.name} ${n.attrs.toSortedMap()}"
        val op = n.child("transform")?.child("opacity")?.attrs?.get("value")?.toFloat() ?: 1f
        val fx = n.all("effect").joinToString(" | ") { e ->
            e.attrs["id"] + "@" + e.attrs["locallyApplied"] + " " + e.children.joinToString(",") { p ->
                p.attrs["name"] + "=" + (p.attrs["value"] ?: "").split(',').joinToString("/") { v -> v.toFloatOrNull()?.let { "%.5f".format(it) } ?: v }
            }
        }
        "shape blend=${n.attrs["blending"] ?: "normal"} op=${"%.5f".format(op)} fill=${n.child("fillColor")?.attrs?.get("value")} " +
            "s=${n.attrs["s"]} label=${n.attrs["label"]} tag=${n.attrs["tag"]} t=${n.attrs["startTime"]}-${n.attrs["endTime"]} id=${n.attrs["id"]} :: $fx"
    }

    @Test fun fixturesRoundTripExactly() {
        for (f in FIXTURES) {
            val original = fixture(f)
            val p = load(original)
            val out = AlightMotion.serialize(p, p.stack, false)
            assertEquals("$f layers/effects/properties", sig(original), sig(out))
            val scene0 = XmlParser.parse(original).attrs; val scene1 = XmlParser.parse(out).attrs
            for (k in scene0.keys - "modifiedTime") assertEquals("$f scene.$k", scene0[k], scene1[k])
            assertTrue(f, AlightMotion.validateXml(out).none { it.level == Level.ERROR })
            // and the re-exported file imports to the same IR
            assertEquals(p.stack.map { it.title }, load(out).stack.map { it.title })
        }
    }

    @Test fun cc3CompatibilityReport() {
        val r = AlightMotion.import(fixture("cc3.xml"))
        assertEquals("5.0.270.1002578", r.report.version)
        assertEquals(setOf("gradientoverlay2", "channelmap", "threshold", "spectralmap", "blink2"), r.report.unsupportedEffects.toSet())
        assertTrue(r.report.blendModes.containsAll(listOf("lighten", "overlay", "screen", "normal")))
        assertEquals(8, r.project.stack.count { it is RawLayerItem }) // 8 bookmarks
        val bc = r.project.stack.filterIsInstance<EffectItem>().first { it.type == EffectType.BRIGHT_CONTRAST }
        assertEquals(-0.28f, bc.v("brightness"), 1e-6f)
        val tune = r.project.stack.filterIsInstance<EffectItem>().first { it.type == EffectType.COLOR_TUNE }
        assertEquals(144.985443f, tune.v("liftHue"), 1e-4f)
        assertEquals(-0.020770f, tune.v("gainLum"), 1e-6f)
        val first = r.project.stack.filterIsInstance<OverlayItem>().first()
        assertEquals(BlendMode.LIGHTEN, first.blend); assertEquals(0f, first.fill, 0f); assertEquals(0.166016f, first.opacity, 1e-6f)
    }

    @Test fun anime4kParsesMediaAndLayers() {
        val r = AlightMotion.import(fixture("anime4k.xml"))
        assertEquals(Canvas(3840, 2160, 30), r.project.canvas)
        assertEquals(listOf("flicker2"), r.report.unsupportedEffects)
        assertEquals(2, r.report.preservedLayers) // <media> + media-filled shape
        assertTrue(r.project.stack.filterIsInstance<OverlayItem>().any { it.blend == BlendMode.HARD_LIGHT && it.liftLocal })
    }

    @Test fun editedFixtureKeepsUnknownStuff() {
        val p = load(fixture("cc3.xml"))
        val edited = p.copy(stack = p.stack.map { if (it is EffectItem && it.type == EffectType.SHARPEN) it.set("strength", 0.7f) else it })
        val out = AlightMotion.serialize(edited, edited.stack, false)
        assertTrue(out.contains("com.alightcreative.spectralmap"))
        assertTrue(out.contains("""name="strength" type="float" value="0.700000""""))
    }

    @Test fun freshProjectUsesRealLayerStructure() {
        val p = CCProject(canvas = Canvas(3840, 2160, 30), stack = Presets.all.first { it.name == "Dark Anime" }.stack)
        val res = AlightMotion.export(p, p.stack, false)
        assertTrue(res.issues.toString(), res.ok)
        val root = XmlParser.parse(res.xml!!)
        val shape = root.children.first { it.name == "shape" }
        assertTrue(shape.child("transform")!!.child("scale")!!.attrs["value"]!!.startsWith("19.2"))
        assertEquals(EffectType.LIFT_ID, shape.all("effect").first().attrs["id"])
        assertEquals("size", shape.children.last().attrs["name"])
    }

    @Test fun wheelIsInvertible() {
        for (rgb in listOf(floatArrayOf(0.1f, -0.05f, 0.02f), floatArrayOf(0f, 0f, 0.079f), floatArrayOf(-0.2f, 0.3f, 0.1f))) {
            val w = Wheel.fromRgb(rgb[0], rgb[1], rgb[2]); val back = Wheel.toRgb(w[0], w[1], w[2])
            for (k in 0..2) assertEquals(rgb[k], back[k], 1e-5f)
        }
    }

    @Test fun nanIsRejected() {
        val bad = EffectItem(EffectType.BRIGHT_CONTRAST).set("contrast", Float.NaN)
        assertFalse(AlightMotion.export(CCProject(stack = listOf(bad)), listOf(bad), false).ok)
    }

    @Test fun parserRejectsDtdAndExternalEntities() {
        val evil = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><scene>&e;</scene>"""
        assertThrows(XmlParseException::class.java) { XmlParser.parse(evil) }
        assertThrows(XmlParseException::class.java) { XmlParser.parse("<scene>&e;</scene>") }
        assertThrows(XmlParseException::class.java) { XmlParser.parse("<scene><a></b></scene>") }
    }

    @Test fun ccforgeAndPackRoundTripPreserveExport() {
        val p = load(fixture("cc3.xml")).copy(smart = SmartControls(darkness = 0.5f))
        val back = CCForgeFormat.read(CCForgeFormat.write(p))
        assertEquals(0.5f, back.smart.darkness, 1e-6f)
        assertEquals(sig(AlightMotion.serialize(p, p.stack, false)), sig(AlightMotion.serialize(back, back.stack, false)))
        val pack = CCForgeFormat.readPack(CCForgeFormat.writePack(p, null, null))
        assertEquals(p.name, pack.name)
    }

    @Test fun everyPresetAndSmartExportsCleanly() {
        for (preset in Presets.all) {
            val w = Analysis.sanity(preset.stack, 1920)
            assertTrue("${preset.name}: $w", w.none { it.contains("black") || it.contains("white") })
            val res = AlightMotion.export(CCProject(stack = preset.stack), preset.stack, true)
            assertTrue("${preset.name}: ${res.issues}", res.ok)
        }
        val smart = Smart.build(SmartControls(0.6f, 0.5f, 0.4f, 0.3f, 0f, 0.4f, 0.5f, 0.5f))
        assertTrue(smart.first() is OverlayItem)
        assertTrue(AlightMotion.export(CCProject(), smart, false).ok)
    }

    @Test fun keyframesRoundTrip() {
        val e = EffectItem(EffectType.BRIGHT_CONTRAST, keyframes = mapOf("contrast" to listOf(Keyframe(0f, 0.1f), Keyframe(2f, 0.3f, Easing.EASE_OUT), Keyframe(4f, 0.2f))))
        val p = CCProject(durationMs = 4000, endMs = 4000, stack = listOf(e))
        val back = load(AlightMotion.serialize(p, p.stack, false)).stack.filterIsInstance<EffectItem>().single()
        val k = back.keyframes["contrast"]!!
        assertEquals(listOf(0f, 2f, 4f), k.map { it.t })
        assertEquals(Easing.EASE_OUT, k[1].easing)
        assertEquals(0.25f, listOf(Keyframe(0f, 0f), Keyframe(4f, 1f)).valueAt(1f), 1e-6f)
    }

    @Test fun layerOpacityScalesEffect() {
        val img = Renderer.testImage(80, 45)
        val full = Stats.of(Renderer.render(img, listOf(EffectItem(EffectType.EXPOSURE).set("exposure", -2f)), 0f, 80)).meanL
        val half = Stats.of(Renderer.render(img, listOf(OverlayItem.adjustment().copy(opacity = 0.5f), EffectItem(EffectType.EXPOSURE).set("exposure", -2f)), 0f, 80)).meanL
        val base = Stats.of(img).meanL
        assertTrue(full < half && half < base)
    }

    @Test fun darknessWithHighlightProtectionKeepsHighlights() {
        val img = Renderer.testImage(160, 90)
        val prot = Stats.of(Renderer.render(img, Smart.build(SmartControls(darkness = 1f, protectHighlights = true)), 0f, 160))
        val naive = Stats.of(Renderer.render(img, Smart.build(SmartControls(darkness = 1f, protectHighlights = false)), 0f, 160))
        assertTrue(prot.meanL < Stats.of(img).meanL)
        assertTrue(prot.p95 >= naive.p95)
    }

    @Test fun identityLutApproximatesToNeutral() {
        val n = 9
        val data = FloatArray(n * n * n * 3)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val i = ((b * n + g) * n + r) * 3
            data[i] = r / (n - 1f); data[i + 1] = g / (n - 1f); data[i + 2] = b / (n - 1f)
        }
        val a = Lut.approximate(LutItem("id", n, data))
        assertTrue("rms ${a.rmsError}", a.rmsError < 0.03f)
    }
}
