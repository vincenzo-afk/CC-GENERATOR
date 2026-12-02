package com.ccforge.app.xml

import com.ccforge.app.model.*
import java.util.Locale

enum class Level { ERROR, WARNING, INFO }
data class Issue(val level: Level, val message: String)

data class CompatReport(
    val application: String,
    val version: String,
    val supportedEffects: Int,
    val supportedProperties: Int,
    val blendModes: Set<String>,
    val unsupportedEffects: List<String>,
    val unknownProperties: List<String>,
    val unknownBlendModes: List<String>,
    val preservedLayers: Int,
) {
    val percent: Int
        get() {
            val total = supportedEffects + unsupportedEffects.size + supportedProperties + unknownProperties.size
            if (total == 0) return 100
            return ((supportedEffects + supportedProperties) * 100f / total).toInt()
        }
}

data class ImportResult(val project: CCProject, val report: CompatReport)
data class ExportResult(val xml: String?, val issues: List<Issue>) {
    val ok get() = xml != null && issues.none { it.level == Level.ERROR }
}

/**
 * Alight Motion v5 target adapter (README §21), modelled on real AM 5.0.270 exports
 * (fixtures: CC 3.xml, 4K ANIME CC.xml).
 *
 * Real structure: <scene> → one <shape s=".rect" fillType="color"> per CC layer. Each layer has
 * <transform>(location, scale, opacity), <fillColor>, a `lift` effect (fill 0 = adjustment layer),
 * then its grading effects, then <property name="size" type="vec2">. `blending` is a shape attribute.
 */
object AlightMotion {
    const val APP = "Alight Motion"
    const val TARGET = "5.x"
    private const val PREFIX = "com.alightcreative."

    // ---------------------------------------------------------------- formatting helpers
    /** Short display formatting. */
    fun f(v: Float): String {
        if (!v.isFinite()) return "NaN"
        val s = String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
        return if (s == "-0") "0" else s
    }

    /** AM writes floats with 6 decimals. */
    fun fx(v: Float): String {
        require(v.isFinite()) { "non-finite value" }
        return String.format(Locale.US, "%.6f", v)
    }

    fun color(argb: Int) = "#%08x".format(argb)

    fun parseColor(s: String?): Int? {
        if (s == null) return null
        val h = s.trim().removePrefix("#")
        return when (h.length) {
            8 -> h.toLongOrNull(16)?.toInt()
            6 -> h.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
            else -> null
        }
    }

    // ---------------------------------------------------------------- EXPORT
    fun export(p: CCProject, stack: List<StackItem>, includeExperimental: Boolean): ExportResult {
        val issues = validate(p, stack, includeExperimental).toMutableList()
        if (issues.any { it.level == Level.ERROR }) return ExportResult(null, issues)
        val xml = try { serialize(p, stack, includeExperimental) } catch (e: Exception) {
            issues += Issue(Level.ERROR, "Serialization failed: ${e.message}"); return ExportResult(null, issues)
        }
        issues += validateXml(xml)
        return ExportResult(xml.takeIf { issues.none { it.level == Level.ERROR } }, issues)
    }

    /** Imported shells are only reused when the canvas still matches the file they came from. */
    private fun templateValid(p: CCProject) =
        p.sceneAttrs["width"] == p.canvas.width.toString() && p.sceneAttrs["height"] == p.canvas.height.toString()

    private class Group(val header: OverlayItem, val nodes: MutableList<XNode> = mutableListOf())

    fun serialize(p: CCProject, stack: List<StackItem>, includeExperimental: Boolean): String {
        val scene = XNode("scene", sceneAttrs(p))
        val tmpl = templateValid(p)
        val usedIds = HashSet<String>()
        var nextId = 742000
        fun uniqueId(pref: String?): String {
            if (pref != null && usedIds.add(pref)) return pref
            while (!usedIds.add((++nextId).toString())) Unit
            return nextId.toString()
        }

        var group: Group? = null
        fun flush() {
            val g = group ?: return
            group = null
            if (g.header.fill <= 0f && g.nodes.isEmpty() && g.header.source == null) return // empty implicit layer
            scene.children += layerNode(p, g, tmpl, ::uniqueId)
        }

        for (item in normaliseKeyframes(p, stack)) {
            if (!item.enabled) continue
            when (item) {
                is OverlayItem -> { flush(); group = Group(item) }
                is EffectItem -> (group ?: Group(OverlayItem.adjustment()).also { group = it }).nodes += effectNode(item)
                is RawEffectItem -> (group ?: Group(OverlayItem.adjustment()).also { group = it }).nodes += item.node.deepCopy()
                is VignetteItem -> if (includeExperimental) {
                    flush()
                    val g = Group(OverlayItem(0xFF000000.toInt(), item.amount, BlendMode.NORMAL, fill = 1f, label = "CC Forge Vignette"))
                    scene.children += layerNode(p, g, false, ::uniqueId).also { n ->
                        n.attrs["s"] = ".roundrect"
                        // Experimental: a black round-rect frame; geometry needs checking in AM.
                        n.children += XNode("property", linkedMapOf("name" to "cornerRadius", "type" to "float", "value" to fx(item.roundness * 50f)))
                    }
                }
                is RawLayerItem -> { flush(); scene.children += item.node.deepCopy() }
                is LutItem -> Unit // preview only
            }
        }
        flush()
        return "<?xml version='1.0' encoding='UTF-8' ?><!--\nCreated by CC Forge for Alight Motion $TARGET\n-->\n" + scene.toXml()
    }

    private fun sceneAttrs(p: CCProject): LinkedHashMap<String, String> {
        val tmpl = templateValid(p)
        val a = LinkedHashMap<String, String>()
        a["title"] = p.name
        a["width"] = p.canvas.width.toString()
        a["height"] = p.canvas.height.toString()
        a["exportWidth"] = (if (tmpl) p.sceneAttrs["exportWidth"] else null) ?: p.canvas.width.toString()
        a["exportHeight"] = (if (tmpl) p.sceneAttrs["exportHeight"] else null) ?: p.canvas.height.toString()
        a["precompose"] = p.sceneAttrs["precompose"] ?: "dynamicResolution"
        a["bgcolor"] = p.sceneAttrs["bgcolor"] ?: "#ff000000"
        a["totalTime"] = p.durationMs.toString()
        a["fps"] = p.canvas.fps.toString()
        a["modifiedTime"] = p.modified.toString()
        for ((k, v) in p.sceneAttrs) if (k !in a) a[k] = v
        if ("retime" !in a) a["retime"] = "freeze"
        if ("retimeAdaptFPS" !in a) a["retimeAdaptFPS"] = "false"
        return a
    }

    private fun defaultShell(p: CCProject): XNode {
        val s = maxOf(p.canvas.width, p.canvas.height) / 200f // 100-unit rect, half-extent → covers frame
        return XNode("shape", linkedMapOf("fillType" to "color", "mediaFillMode" to "stretch", "s" to ".rect")).apply {
            children += XNode("transform").apply {
                children += XNode("location", linkedMapOf("value" to "${fx(p.canvas.width / 2f)},${fx(p.canvas.height / 2f)},${fx(0f)}"))
                children += XNode("scale", linkedMapOf("value" to "${fx(s)},${fx(s)}"))
            }
            children += XNode("fillColor", linkedMapOf("value" to "#ffffffff"))
            children += XNode("property", linkedMapOf("name" to "size", "type" to "vec2", "value" to "${fx(100f)},${fx(100f)}"))
        }
    }

    private fun layerNode(p: CCProject, g: Group, tmpl: Boolean, uniqueId: (String?) -> String): XNode {
        val h = g.header
        val src = h.source?.takeIf { tmpl }
        val shell = (src ?: p.layerShell?.takeIf { tmpl })?.deepCopy() ?: defaultShell(p)
        val oldLift = shell.children.firstOrNull { it.name == "effect" && it.attrs["id"] == EffectType.LIFT_ID }
        shell.children.removeAll { it.name == "effect" }
        // Attribute order mirrors AM: id, label/tag, startTime, endTime, fillType, blending, ...
        val attrs = LinkedHashMap<String, String>()
        attrs["id"] = uniqueId(src?.attrs?.get("id"))
        val label = if (src != null) src.attrs["label"] else h.label ?: "CC Forge Layer"
        label?.let { attrs["label"] = it }
        src?.attrs?.get("tag")?.let { attrs["tag"] = it }
        val st = src?.attrs?.get("startTime")?.toLongOrNull()?.coerceIn(p.startMs, p.endMs) ?: p.startMs
        val en = src?.attrs?.get("endTime")?.toLongOrNull()?.coerceIn(p.startMs, p.endMs) ?: p.endMs
        attrs["startTime"] = st.toString(); attrs["endTime"] = en.toString()
        attrs["fillType"] = shell.attrs["fillType"] ?: "color"
        if (h.blend != BlendMode.NORMAL) attrs["blending"] = h.blend.am
        for ((k, v) in shell.attrs) if (k !in attrs && k !in setOf("id", "label", "tag", "startTime", "endTime", "blending")) attrs[k] = v
        shell.attrs.clear(); shell.attrs.putAll(attrs)

        // transform/opacity (AM omits it at 100%)
        val t = shell.child("transform") ?: XNode("transform").also { shell.children.add(0, it) }
        t.children.removeAll { it.name == "opacity" }
        if (h.opacity < 0.9999f) t.children += XNode("opacity", linkedMapOf("value" to fx(h.opacity)))
        // fill colour
        val fc = shell.child("fillColor") ?: XNode("fillColor").also { shell.children.add(shell.children.indexOf(t) + 1, it) }
        fc.attrs["value"] = color(h.color)
        // effects go after fillColor, before trailing <property> children
        val lift = oldLift ?: XNode("effect", linkedMapOf("id" to EffectType.LIFT_ID, "locallyApplied" to h.liftLocal.toString())).apply {
            children += XNode("property", linkedMapOf("name" to "fill", "type" to "float", "value" to fx(0f)))
        }
        lift.attrs["locallyApplied"] = h.liftLocal.toString()
        (lift.children.firstOrNull { it.attrs["name"] == "fill" } ?: XNode("property", linkedMapOf("name" to "fill", "type" to "float")).also { lift.children += it })
            .attrs["value"] = fx(h.fill)
        // A layer imported without a lift effect (e.g. a plain black round-rect) stays without one.
        val skipLift = src != null && oldLift == null && h.fill >= 1f
        var at = shell.children.indexOfFirst { it.name == "property" }.let { if (it < 0) shell.children.size else it }
        for (n in (if (skipLift) emptyList() else listOf(lift)) + g.nodes) shell.children.add(at++, n)
        return shell
    }

    private fun effectNode(e: EffectItem): XNode {
        val src = e.source
        val n = src?.deepCopy() ?: XNode("effect", linkedMapOf("id" to e.type.amId, "locallyApplied" to "false"))
        val spanSec = 1f // keyframe times are already normalised by the caller (see Keyframes note)
        for ((amName, defs) in e.type.params.groupBy { it.amName }) {
            val existing = findProp(n, amName)
            val allDefault = defs.all { e.v(it.key) == it.default } && defs.none { (e.keyframes[it.key]?.size ?: 0) >= 2 }
            if (existing == null && src != null && allDefault) continue // keep the file minimal, like AM
            val node = existing ?: XNode("property", linkedMapOf("name" to amName)).also { n.children += it }
            node.children.clear()
            if (defs.size == 1 && defs[0].component < 0) {
                val d = defs[0]
                node.attrs["type"] = "float"
                val kfs = e.keyframes[d.key].orEmpty()
                if (kfs.size >= 2) {
                    node.attrs.remove("value")
                    for (k in kfs.sortedBy { it.t }) node.children += XNode(
                        "kf", linkedMapOf("t" to fx((k.t / spanSec).coerceIn(0f, 1f)), "v" to fx(k.v), "e" to k.easing.am)
                    )
                } else node.attrs["value"] = fx(e.v(d.key))
            } else {
                node.attrs["type"] = "vec3"
                node.attrs["value"] = defs.sortedBy { it.component }.joinToString(",") { fx(e.v(it.key)) }
            }
        }
        for (c in e.type.colors) {
            val node = findProp(n, c.amName) ?: XNode("property", linkedMapOf("name" to c.amName)).also { n.children += it }
            node.attrs["type"] = "color"; node.attrs["value"] = color(e.colors[c.key] ?: c.default)
        }
        return n
    }

    private fun findProp(effect: XNode, name: String): XNode? =
        effect.children.firstOrNull { it.name == "property" && it.attrs["name"] == name }

    // ---------------------------------------------------------------- VALIDATION (README §22, §43)
    fun validate(p: CCProject, stack: List<StackItem>, includeExperimental: Boolean): List<Issue> {
        val out = mutableListOf<Issue>()
        if (p.canvas.width !in 16..8192 || p.canvas.height !in 16..8192) out += Issue(Level.ERROR, "Canvas size out of range")
        if (p.canvas.fps !in 1..240) out += Issue(Level.ERROR, "FPS out of range")
        if (p.durationMs <= 0) out += Issue(Level.ERROR, "Duration must be positive")
        if (p.startMs < 0 || p.endMs <= p.startMs || p.endMs > p.durationMs) out += Issue(Level.ERROR, "Invalid time range (start < end ≤ duration)")
        if (stack.none { it.enabled && it !is LutItem }) out += Issue(Level.WARNING, "Stack is empty — the XML will contain no grade")
        for (item in stack) {
            if (!item.enabled) { if (item is RawEffectItem) out += Issue(Level.INFO, "${item.effectId} removed (not preserved)"); continue }
            when (item) {
                is EffectItem -> {
                    for (d in item.type.params) {
                        val vals = listOf(item.v(d.key)) + item.keyframes[d.key].orEmpty().map { it.v }
                        if (vals.any { !it.isFinite() }) out += Issue(Level.ERROR, "${item.type.label}: ${d.label} is not a number")
                        else if (vals.any { it < d.min || it > d.max }) out += Issue(Level.WARNING, "${item.type.label}: ${d.label} is outside the usual range")
                    }
                    if (item.keyframes.values.any { it.size >= 2 }) out += Issue(Level.WARNING, "${item.type.label}: keyframe encoding is unverified — test the import in Alight Motion")
                }
                is OverlayItem -> {
                    if (item.opacity !in 0f..1f || !item.opacity.isFinite()) out += Issue(Level.ERROR, "Layer opacity must be 0–100%")
                    if (item.fill !in 0f..1f || !item.fill.isFinite()) out += Issue(Level.ERROR, "Layer fill must be 0–1")
                    if (!item.blend.verified) out += Issue(Level.WARNING, "Blend mode '${item.blend.label}' hasn't been seen in a real Alight Motion CC yet")
                }
                is VignetteItem -> out += if (includeExperimental) Issue(Level.WARNING, "Vignette layer is experimental")
                else Issue(Level.INFO, "Vignette skipped (enable experimental export to include)")
                is LutItem -> out += Issue(Level.INFO, "LUT '${item.name}' is preview-only; use 'Approximate' to convert it")
                is RawEffectItem -> out += Issue(Level.INFO, "Preserving unsupported effect ${item.effectId.substringAfterLast('.')}")
                is RawLayerItem -> Unit
            }
        }
        return out
    }

    /** Structural/numerical/compatibility checks on generated XML. */
    fun validateXml(xml: String): List<Issue> {
        val out = mutableListOf<Issue>()
        val root = try { XmlParser.parse(xml) } catch (e: XmlParseException) {
            return listOf(Issue(Level.ERROR, "Generated XML is not parseable: ${e.message}"))
        }
        if (root.name != "scene") out += Issue(Level.ERROR, "Root element must be <scene>")
        for (a in listOf("width", "height", "fps", "totalTime")) if (root.attrs[a]?.toIntOrNull() == null) out += Issue(Level.ERROR, "<scene> missing numeric '$a'")
        val ids = HashSet<String>()
        for (n in root.children) if (n.name == "shape") {
            val id = n.attrs["id"]
            if (id == null || !ids.add(id)) out += Issue(Level.ERROR, "Layer id missing or duplicated: $id")
        }
        for (n in root.descendants()) {
            if (n.name == "effect" && n.attrs["id"]?.startsWith(PREFIX) != true) out += Issue(Level.WARNING, "Non-Alight effect id '${n.attrs["id"]}'")
            n.attrs["blending"]?.let { if (BlendMode.parse(it) == null) out += Issue(Level.WARNING, "Unknown blend mode '$it'") }
            if (n.name == "property" && n.attrs["type"] == "float") {
                val v = n.attrs["value"]
                if (v != null && v.toFloatOrNull()?.isFinite() != true) out += Issue(Level.ERROR, "Invalid float '${n.attrs["name"]}=$v'")
            }
            if (n.name == "property" && n.attrs["type"] == "vec3") {
                val parts = n.attrs["value"]?.split(',')
                if (parts?.size != 3 || parts.any { it.toFloatOrNull()?.isFinite() != true }) out += Issue(Level.ERROR, "Invalid vec3 '${n.attrs["name"]}'")
            }
            if (n.name == "fillColor" && parseColor(n.attrs["value"]) == null) out += Issue(Level.ERROR, "Invalid color '${n.attrs["value"]}'")
            if (n.name == "opacity" && n.attrs["value"]?.toFloatOrNull()?.let { it in 0f..1f } != true) out += Issue(Level.ERROR, "Invalid opacity")
        }
        if (out.none { it.level == Level.ERROR }) out += Issue(Level.INFO, "XML re-parsed OK: ${root.children.count { it.name == "shape" }} layers, ${root.descendants().count { it.name == "effect" }} effects")
        return out
    }

    // ---------------------------------------------------------------- IMPORT (README §24, §36, §37)
    fun import(xml: String): ImportResult {
        val root = XmlParser.parse(xml)
        if (root.name != "scene") throw XmlParseException("Not an Alight Motion project: root is <${root.name}>, expected <scene>")
        val stack = mutableListOf<StackItem>()
        var supEff = 0; var supProps = 0
        val unsupported = mutableListOf<String>(); val unknownProps = mutableListOf<String>()
        val blends = mutableSetOf<String>(); val unknownBlends = mutableListOf<String>()
        var preserved = 0
        var shell: XNode? = null

        for (layer in root.children) {
            val fill = layer.child("fillColor")?.let { parseColor(it.attrs["value"]) }
            val isColorShape = layer.name == "shape" && fill != null && (layer.attrs["fillType"] ?: "color") == "color"
            if (!isColorShape) { stack += RawLayerItem(layer); preserved++; continue }
            if (shell == null) shell = layer.deepCopy()
            val effects = layer.all("effect")
            val liftNode = effects.firstOrNull { it.attrs["id"] == EffectType.LIFT_ID }
            val liftFill = liftNode?.children?.firstOrNull { it.attrs["name"] == "fill" }?.attrs?.get("value")?.toFloatOrNull()
            val blendStr = layer.attrs["blending"]
            val blend = blendStr?.let { BlendMode.parse(it).also { b -> if (b == null) unknownBlends += it } } ?: BlendMode.NORMAL
            blends += blend.am
            val opacity = layer.child("transform")?.child("opacity")?.attrs?.get("value")?.toFloatOrNull() ?: 1f
            if (liftNode != null) { supEff++; supProps++ }
            stack += OverlayItem(
                color = fill!!, opacity = opacity.coerceIn(0f, 1f), blend = blend,
                fill = (liftFill ?: 1f).coerceIn(0f, 1f), liftLocal = liftNode?.attrs?.get("locallyApplied") == "true",
                source = layer, label = layer.attrs["label"],
            )
            for (eff in effects) {
                if (eff === liftNode) continue
                val id = eff.attrs["id"].orEmpty()
                val type = EffectType.byAmId(id)
                if (type == null) { unsupported += id.substringAfterLast('.'); stack += RawEffectItem(eff); continue }
                supEff++
                val (item, known, unknown) = parseEffect(type, eff)
                supProps += known; unknownProps += unknown.map { "${type.shortId}.$it" }
                stack += item
            }
        }
        val w = root.attrs["width"]?.toIntOrNull() ?: 1920
        val h = root.attrs["height"]?.toIntOrNull() ?: 1080
        val fps = root.attrs["fps"]?.toFloatOrNull()?.toInt() ?: 30
        val total = root.attrs["totalTime"]?.toLongOrNull() ?: 5000
        val project = CCProject(
            name = root.attrs["title"] ?: "Imported CC",
            canvas = Canvas(w, h, fps),
            durationMs = total, startMs = 0, endMs = total,
            stack = stack,
            sceneAttrs = LinkedHashMap(root.attrs),
            layerShell = shell,
            category = "Imported",
        )
        val isAm = root.attrs["am"]?.contains("alightcreative") == true ||
            root.descendants().any { it.name == "effect" && it.attrs["id"]?.startsWith(PREFIX) == true }
        val amVer = root.attrs["am"]?.substringAfter('/', "")?.takeIf { it.isNotEmpty() } ?: root.attrs["amver"] ?: "unknown"
        val report = CompatReport(
            application = if (isAm) APP else "Unknown (scene XML)",
            version = amVer,
            supportedEffects = supEff, supportedProperties = supProps, blendModes = blends,
            unsupportedEffects = unsupported, unknownProperties = unknownProps,
            unknownBlendModes = unknownBlends, preservedLayers = preserved,
        )
        return ImportResult(project, report)
    }

    private fun parseEffect(type: EffectType, eff: XNode): Triple<EffectItem, Int, List<String>> {
        val values = type.params.associate { it.key to it.default }.toMutableMap()
        val colors = type.colors.associate { it.key to it.default }.toMutableMap()
        val kfs = mutableMapOf<String, List<Keyframe>>()
        var known = 0; val unknown = mutableListOf<String>()
        for (c in eff.children) {
            if (c.name != "property") continue
            val name = c.attrs["name"] ?: continue
            val raw = c.attrs["value"]
            val defs = type.params.filter { it.amName == name }
            val cdef = type.colors.firstOrNull { it.amName == name }
            when {
                cdef != null -> { parseColor(raw)?.let { colors[cdef.key] = it }; known++ }
                defs.size == 1 && defs[0].component < 0 -> {
                    known++
                    val kf = c.children.filter { it.name == "kf" || it.name == "keyframe" }
                    if (kf.isNotEmpty()) {
                        kfs[defs[0].key] = kf.mapNotNull { k ->
                            val t = k.attrs["t"]?.toFloatOrNull() ?: return@mapNotNull null
                            val v = k.attrs["v"]?.toFloatOrNull() ?: return@mapNotNull null
                            Keyframe(t, v, Easing.parse(k.attrs["e"])) // normalised 0..1; see fixKeyframeTimes
                        }
                        values[defs[0].key] = kfs[defs[0].key]?.firstOrNull()?.v ?: defs[0].default
                    } else raw?.toFloatOrNull()?.let { values[defs[0].key] = it }
                }
                defs.isNotEmpty() -> {
                    known++
                    val parts = raw?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()
                    for (d in defs) parts.getOrNull(d.component)?.let { values[d.key] = it }
                }
                else -> unknown += name
            }
        }
        return Triple(EffectItem(type, values, colors, kfs, source = eff), known, unknown)
    }

    /** Keyframes are stored in seconds in the IR but normalised (0..1 of the layer) in XML. */
    fun fixKeyframeTimes(p: CCProject): CCProject {
        val span = (p.endMs - p.startMs) / 1000f
        return p.copy(stack = p.stack.map { s ->
            if (s is EffectItem && s.keyframes.isNotEmpty())
                s.copy(keyframes = s.keyframes.mapValues { (_, l) -> l.map { it.copy(t = it.t * span) } })
            else s
        })
    }

    /** Converts keyframe seconds → normalised times before serialisation. */
    fun normaliseKeyframes(p: CCProject, stack: List<StackItem>): List<StackItem> {
        val span = ((p.endMs - p.startMs).coerceAtLeast(1)) / 1000f
        return stack.map { s ->
            if (s is EffectItem && s.keyframes.isNotEmpty())
                s.copy(keyframes = s.keyframes.mapValues { (_, l) -> l.map { it.copy(t = it.t / span) } })
            else s
        }
    }
}
