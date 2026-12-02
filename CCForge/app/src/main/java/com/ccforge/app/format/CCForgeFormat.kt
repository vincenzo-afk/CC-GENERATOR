package com.ccforge.app.format

import com.ccforge.app.model.*
import com.ccforge.app.xml.AlightMotion
import com.ccforge.app.xml.XNode
import com.ccforge.app.xml.XmlParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Native CC Forge document format, `*.ccforge` (README §19–20). */
object CCForgeFormat {
    const val FORMAT = "ccforge"
    const val VERSION = 1

    fun toJson(p: CCProject): JSONObject = JSONObject().apply {
        put("format", FORMAT); put("version", VERSION)
        put("name", p.name); put("presetVersion", p.version); put("author", p.author)
        put("category", p.category); put("created", p.created); put("modified", p.modified)
        put("target", JSONObject().put("application", "alight-motion").put("version", AlightMotion.TARGET))
        put("canvas", JSONObject().put("width", p.canvas.width).put("height", p.canvas.height).put("fps", p.canvas.fps))
        put("timeline", JSONObject().put("duration", p.durationMs).put("start", p.startMs).put("end", p.endMs))
        put("smart", JSONObject().apply {
            val s = p.smart
            put("darkness", s.darkness); put("cinematic", s.cinematic); put("vibrance", s.vibrance)
            put("cold", s.cold); put("warm", s.warm); put("moody", s.moody); put("crisp", s.crisp)
            put("soft", s.soft); put("protectHighlights", s.protectHighlights)
        })
        put("effects", JSONArray().apply { p.stack.filter { it !is LutItem }.forEach { put(itemJson(it)) } })
        if (p.sceneAttrs.isNotEmpty()) put("sceneAttrs", JSONObject(p.sceneAttrs as Map<*, *>))
        p.layerShell?.let { put("layerShell", it.toXml().toString()) }
    }

    private fun itemJson(i: StackItem): JSONObject = JSONObject().apply {
        put("enabled", i.enabled)
        when (i) {
            is EffectItem -> {
                put("type", i.type.name)
                put("values", JSONObject(i.values as Map<*, *>))
                put("colors", JSONObject(i.colors.mapValues { AlightMotion.color(it.value) } as Map<*, *>))
                if (i.keyframes.isNotEmpty()) put("keyframes", JSONObject().apply {
                    for ((k, l) in i.keyframes) put(k, JSONArray().apply {
                        l.forEach { put(JSONObject().put("t", it.t.toDouble()).put("v", it.v.toDouble()).put("easing", it.easing.name)) }
                    })
                })
                i.source?.let { put("source", it.toXml().toString()) }
            }
            is OverlayItem -> {
                put("type", "overlay"); put("color", AlightMotion.color(i.color))
                put("opacity", i.opacity.toDouble()); put("blend", i.blend.name)
                put("fill", i.fill.toDouble()); put("liftLocal", i.liftLocal)
                i.label?.let { put("label", it) }
                i.source?.let { put("source", it.toXml().toString()) }
            }
            is VignetteItem -> {
                put("type", "vignette"); put("amount", i.amount.toDouble()); put("softness", i.softness.toDouble())
                put("size", i.size.toDouble()); put("roundness", i.roundness.toDouble())
            }
            is RawEffectItem -> { put("type", "raw-effect"); put("xml", i.node.toXml().toString()) }
            is RawLayerItem -> { put("type", "raw-layer"); put("xml", i.node.toXml().toString()) }
            is LutItem -> Unit
        }
    }

    fun fromJson(o: JSONObject): CCProject {
        require(o.optString("format") == FORMAT) { "Not a .ccforge file" }
        require(o.optInt("version") <= VERSION) { "File was made by a newer CC Forge (v${o.optInt("version")})" }
        val c = o.optJSONObject("canvas") ?: JSONObject()
        val t = o.optJSONObject("timeline") ?: JSONObject()
        val s = o.optJSONObject("smart") ?: JSONObject()
        val fx = o.optJSONArray("effects") ?: JSONArray()
        val scene = o.optJSONObject("sceneAttrs")?.let { j -> j.keys().asSequence().associateWith { j.getString(it) } }.orEmpty()
        val dur = t.optLong("duration", 5000)
        return CCProject(
            name = o.optString("name", "Untitled CC"),
            version = o.optString("presetVersion", "1.0"),
            author = o.optString("author", ""),
            category = o.optString("category", "Custom"),
            created = o.optLong("created", System.currentTimeMillis()),
            modified = o.optLong("modified", System.currentTimeMillis()),
            canvas = Canvas(c.optInt("width", 1920), c.optInt("height", 1080), c.optInt("fps", 30)),
            durationMs = dur, startMs = t.optLong("start", 0), endMs = t.optLong("end", dur),
            smart = SmartControls(
                s.optDouble("darkness", 0.0).toFloat(), s.optDouble("cinematic", 0.0).toFloat(),
                s.optDouble("vibrance", 0.0).toFloat(), s.optDouble("cold", 0.0).toFloat(),
                s.optDouble("warm", 0.0).toFloat(), s.optDouble("moody", 0.0).toFloat(),
                s.optDouble("crisp", 0.0).toFloat(), s.optDouble("soft", 0.0).toFloat(),
                s.optBoolean("protectHighlights", true),
            ),
            stack = (0 until fx.length()).mapNotNull { itemFromJson(fx.getJSONObject(it)) },
            sceneAttrs = scene,
            layerShell = o.optString("layerShell").takeIf { it.isNotEmpty() }?.let { XmlParser.parse(it) },
        )
    }

    private fun itemFromJson(o: JSONObject): StackItem? {
        val en = o.optBoolean("enabled", true)
        return when (val type = o.optString("type")) {
            "overlay" -> OverlayItem(
                AlightMotion.parseColor(o.optString("color")) ?: 0xFF000000.toInt(),
                o.optDouble("opacity", 1.0).toFloat(), BlendMode.parse(o.optString("blend")) ?: BlendMode.NORMAL,
                fill = o.optDouble("fill", 1.0).toFloat(), liftLocal = o.optBoolean("liftLocal", false), enabled = en,
                source = o.optString("source").takeIf { it.isNotEmpty() }?.let { XmlParser.parse(it) },
                label = o.optString("label").takeIf { it.isNotEmpty() },
            )
            "vignette" -> VignetteItem(
                o.optDouble("amount", 0.6).toFloat(), o.optDouble("softness", 0.45).toFloat(),
                o.optDouble("size", 0.75).toFloat(), o.optDouble("roundness", 0.6).toFloat(), en,
            )
            "raw-effect" -> RawEffectItem(XmlParser.parse(o.getString("xml")), en)
            "raw-layer" -> RawLayerItem(XmlParser.parse(o.getString("xml")), en)
            else -> {
                val et = EffectType.entries.firstOrNull { it.name == type } ?: return null
                val vals = o.optJSONObject("values")
                val cols = o.optJSONObject("colors")
                val kfo = o.optJSONObject("keyframes")
                EffectItem(
                    et,
                    values = et.params.associate { d -> d.key to (vals?.optDouble(d.key, d.default.toDouble())?.toFloat() ?: d.default) },
                    colors = et.colors.associate { d -> d.key to (AlightMotion.parseColor(cols?.optString(d.key)) ?: d.default) },
                    keyframes = kfo?.keys()?.asSequence()?.associateWith { k ->
                        val a = kfo.getJSONArray(k)
                        (0 until a.length()).map { i ->
                            val j = a.getJSONObject(i)
                            Keyframe(j.getDouble("t").toFloat(), j.getDouble("v").toFloat(), Easing.parse(j.optString("easing")))
                        }
                    }.orEmpty(),
                    enabled = en,
                    source = o.optString("source").takeIf { it.isNotEmpty() }?.let { XmlParser.parse(it) },
                )
            }
        }
    }

    fun write(p: CCProject): String = toJson(p).toString(2)
    fun read(s: String): CCProject = fromJson(JSONObject(s))

    // ---------------------------------------------------------------- .ccpack (README §35)
    fun safeName(n: String) = n.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "CC" }.replace(' ', '_')

    fun writePack(p: CCProject, xml: String?, previewPng: ByteArray?): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
            put("preset.json", write(p).toByteArray())
            put("metadata.json", JSONObject().apply {
                put("name", p.name); put("version", p.version); put("author", p.author); put("category", p.category)
                put("created", p.created); put("modified", p.modified)
                put("target", "Alight Motion ${AlightMotion.TARGET}"); put("generator", "CC Forge")
            }.toString(2).toByteArray())
            previewPng?.let { put("preview.png", it) }
            xml?.let { put("${safeName(p.name)}.xml", it.toByteArray()) }
        }
        return bos.toByteArray()
    }

    /** Reads a .ccpack. Entries are size-limited and never written to disk (zip-slip safe). */
    fun readPack(bytes: ByteArray): CCProject {
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var e = z.nextEntry
            var xml: String? = null
            while (e != null) {
                val data = readLimited(z, 8 * 1024 * 1024)
                when {
                    e.name == "preset.json" -> return read(String(data))
                    e.name.endsWith(".xml") -> xml = String(data)
                }
                e = z.nextEntry
            }
            xml?.let { return AlightMotion.fixKeyframeTimes(AlightMotion.import(it).project) }
        }
        throw IllegalArgumentException("Pack contains no preset.json or XML")
    }

    private fun readLimited(z: ZipInputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
        while (true) {
            val n = z.read(buf); if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= max) { "Pack entry too large" }
        }
        return out.toByteArray()
    }
}

/** On-device CC library (README §19): save, duplicate, rename, delete. */
class Library(private val dir: File) {
    init { dir.mkdirs() }

    data class Entry(val file: File, val project: CCProject)

    fun list(): List<Entry> = dir.listFiles { f -> f.name.endsWith(".ccforge") }.orEmpty()
        .mapNotNull { f -> runCatching { Entry(f, CCForgeFormat.read(f.readText())) }.getOrNull() }
        .sortedByDescending { it.project.modified }

    fun save(p: CCProject, existing: File? = null): File {
        val f = existing ?: uniqueFile(p.name)
        f.writeText(CCForgeFormat.write(p.copy(modified = System.currentTimeMillis())))
        return f
    }

    fun duplicate(e: Entry): File = save(e.project.copy(name = e.project.name + " copy", created = System.currentTimeMillis()))
    fun rename(e: Entry, name: String) { save(e.project.copy(name = name), e.file) }
    fun delete(e: Entry) { e.file.delete() }

    private fun uniqueFile(name: String): File {
        val base = CCForgeFormat.safeName(name)
        var f = File(dir, "$base.ccforge"); var n = 2
        while (f.exists()) f = File(dir, "${base}_${n++}.ccforge")
        return f
    }
}
