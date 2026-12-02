package com.ccforge.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ccforge.app.engine.*
import com.ccforge.app.format.CCForgeFormat
import com.ccforge.app.format.Library
import com.ccforge.app.model.*
import com.ccforge.app.xml.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

class ForgeViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val library = Library(File(app.filesDir, "library"))

    var project by mutableStateOf(CCProject(stack = Presets.all.first { it.name == "Dark Anime" }.stack, name = "Dark Anime"))
        private set
    var libraryFile: File? by mutableStateOf(null)
        private set
    private val undo = ArrayDeque<CCProject>()
    private val redo = ArrayDeque<CCProject>()

    var source: Img = Renderer.testImage(640, 360)
        private set
    var original: Bitmap? by mutableStateOf(null)
        private set
    var graded: Bitmap? by mutableStateOf(null)
        private set
    var gradedImg: Img? by mutableStateOf(null)
        private set
    var split by mutableStateOf(0.5f)
    var playhead by mutableStateOf(0f)
    var playing by mutableStateOf(false)
        private set
    var videoUri: Uri? by mutableStateOf(null)
        private set
    var videoDurationSec by mutableStateOf(0f)
        private set

    var includeExperimental by mutableStateOf(false)
    var compat: CompatReport? by mutableStateOf(null)
        private set
    var issues: List<Issue> by mutableStateOf(emptyList())
        private set
    var sanity: List<String> by mutableStateOf(emptyList())
        private set
    var message: String? by mutableStateOf(null)
    var thumbnails: Map<String, Bitmap> by mutableStateOf(emptyMap())
        private set
    var variations: List<Pair<String, List<StackItem>>> by mutableStateOf(emptyList())
        private set
    var variationThumbs: Map<String, Bitmap> by mutableStateOf(emptyMap())
        private set
    var libraryEntries: List<Library.Entry> by mutableStateOf(emptyList())
        private set
    var lutApprox: Lut.Approximation? by mutableStateOf(null)
        private set

    val effectiveStack: List<StackItem> get() = project.stack + Smart.build(project.smart)

    private var renderJob: Job? = null
    private var thumbJob: Job? = null
    private var frameJob: Job? = null
    private var playJob: Job? = null

    init {
        setSource(source)
        refreshLibrary()
    }

    // ------------------------------------------------------------------ editing
    fun update(record: Boolean = true, f: (CCProject) -> CCProject) {
        val next = f(project)
        if (next == project) return
        if (record) { undo.addLast(project); if (undo.size > 100) undo.removeFirst(); redo.clear() }
        project = next.copy(modified = System.currentTimeMillis())
        render()
    }

    /** Push an undo snapshot before a continuous edit (slider drag, reorder drag). */
    fun checkpoint() { undo.addLast(project); if (undo.size > 100) undo.removeFirst(); redo.clear() }
    fun moveNoUndo(from: Int, to: Int) = update(record = false) { p ->
        if (from !in p.stack.indices || to !in p.stack.indices) p
        else p.copy(stack = p.stack.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun canUndo() = undo.isNotEmpty()
    fun canRedo() = redo.isNotEmpty()
    fun undo() { undo.removeLastOrNull()?.let { redo.addLast(project); project = it; render() } }
    fun redo() { redo.removeLastOrNull()?.let { undo.addLast(project); project = it; render() } }

    fun setStack(s: List<StackItem>) = update { it.copy(stack = s) }
    fun replaceItem(item: StackItem, record: Boolean = true) = update(record) { p -> p.copy(stack = p.stack.map { if (it.id == item.id) item else it }) }
    fun removeItem(id: String) = update { p -> p.copy(stack = p.stack.filterNot { it.id == id }) }
    fun duplicateItem(id: String) = update { p ->
        val i = p.stack.indexOfFirst { it.id == id }
        if (i < 0) p else p.copy(stack = p.stack.toMutableList().apply { add(i + 1, p.stack[i].duplicate()) })
    }
    fun move(from: Int, to: Int) = update { p ->
        if (from !in p.stack.indices || to !in p.stack.indices) p
        else p.copy(stack = p.stack.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun addItem(item: StackItem) = update { it.copy(stack = it.stack + item) }
    fun setSmart(s: SmartControls, record: Boolean = false) = update(record) { it.copy(smart = s) }
    fun bakeSmart() = update {
        it.copy(stack = it.stack + Smart.build(it.smart).map { s -> if (s is EffectItem) s.copy(smart = false, id = newId()) else s.duplicate() }, smart = SmartControls())
    }

    fun newProject() {
        update { CCProject(canvas = it.canvas) }
        libraryFile = null; compat = null
    }

    fun applyPreset(p: Preset) {
        update { it.copy(stack = p.stack.map { s -> s.duplicate() }, name = p.name, category = p.category, smart = SmartControls()) }
        libraryFile = null
    }

    fun applyStack(name: String, stack: List<StackItem>) {
        update { it.copy(stack = stack.map { s -> s.duplicate() }, name = name) }
        libraryFile = null
    }

    // ------------------------------------------------------------------ preview
    private fun setSource(img: Img) {
        source = img
        original = img.toBitmap()
        render()
        renderThumbnails()
    }

    fun render() {
        renderJob?.cancel()
        val src = source; val stack = effectiveStack; val t = playhead; val w = project.canvas.width
        renderJob = viewModelScope.launch(Dispatchers.Default) {
            val out = Renderer.render(src, stack, t, w)
            ensureActive()
            val bmp = out.toBitmap()
            withContext(Dispatchers.Main) { graded = bmp; gradedImg = out }
        }
    }

    fun setPlayheadSec(t: Float) {
        playhead = t
        if (videoUri != null) loadVideoFrame() else render()
    }

    fun togglePlay() {
        if (playing) { playJob?.cancel(); playing = false; return }
        playing = true
        playJob = viewModelScope.launch {
            val start = project.startMs / 1000f; val end = project.endMs / 1000f
            if (playhead !in start..end) playhead = start
            while (isActive) {
                delay(125)
                var t = playhead + 0.125f
                if (t > end) t = start
                setPlayheadSec(t)
            }
        }
    }

    fun renderThumbnails() {
        thumbJob?.cancel()
        val small = downscale(source, 200)
        thumbJob = viewModelScope.launch(Dispatchers.Default) {
            val map = LinkedHashMap<String, Bitmap>()
            map["Original"] = small.toBitmap()
            for (p in Presets.all) {
                ensureActive()
                map[p.name] = Renderer.render(small, p.stack, 0f, 1920).toBitmap()
            }
            withContext(Dispatchers.Main) { thumbnails = map }
        }
    }

    fun loadImage(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val bmp = decodeSampled(uri, 1280) ?: error("Unsupported image")
            val img = bitmapToImg(bmp, 720)
            withContext(Dispatchers.Main) { videoUri = null; videoDurationSec = 0f; setSource(img) }
        } catch (e: Exception) { msg("Couldn't open image: ${e.message}") }
    }

    fun loadVideo(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(ctx, uri)
            val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000f
            r.release()
            withContext(Dispatchers.Main) {
                videoUri = uri; videoDurationSec = dur
                update(record = false) { p ->
                    val ms = (dur * 1000).toLong().coerceAtLeast(1000)
                    p.copy(durationMs = max(p.durationMs, ms), endMs = if (p.endMs == p.durationMs) max(p.durationMs, ms) else p.endMs)
                }
                playhead = 0f
                loadVideoFrame()
            }
        } catch (e: Exception) { msg("Couldn't open video: ${e.message}") }
    }

    /** Video preview: decode only the frame under the playhead (proxy frames, README §10). */
    private fun loadVideoFrame() {
        val uri = videoUri ?: return
        frameJob?.cancel()
        val t = playhead.coerceIn(0f, max(0f, videoDurationSec - 0.05f))
        frameJob = viewModelScope.launch(Dispatchers.IO) {
            delay(40)
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                val bmp = r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@launch
                val img = bitmapToImg(bmp, 720)
                ensureActive()
                withContext(Dispatchers.Main) { source = img; original = img.toBitmap(); render() }
            } catch (e: Exception) { if (e !is CancellationException) msg("Frame decode failed: ${e.message}") }
            finally { r.release() }
        }
    }

    // ------------------------------------------------------------------ smart / variations / reference / LUT
    fun generateVariations(count: Int) {
        val seed = System.nanoTime()
        val base = effectiveStack.map { if (it is EffectItem && it.smart) it.copy(smart = false, id = newId()) else it }
        val vars = Randomizer.variations(base, project.name, count, seed)
        variations = vars
        val small = downscale(source, 200)
        viewModelScope.launch(Dispatchers.Default) {
            val m = vars.associate { (n, s) -> n to Renderer.render(small, s, 0f, project.canvas.width).toBitmap() }
            withContext(Dispatchers.Main) { variationThumbs = m }
        }
    }

    fun saveVariation(name: String, stack: List<StackItem>) {
        library.save(project.copy(name = name, stack = stack, smart = SmartControls(), created = System.currentTimeMillis()))
        refreshLibrary(); msg("Saved “$name” to library")
    }

    fun matchReference(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val ref = bitmapToImg(decodeSampled(uri, 800) ?: error("Unsupported image"), 400)
            val stack = Analysis.matchReference(downscale(source, 400), ref)
            withContext(Dispatchers.Main) {
                update { it.copy(stack = stack, smart = SmartControls(), name = "Reference Match") }
                msg("Grade approximated from reference (colour only — not lighting, masks or compositing)")
            }
        } catch (e: Exception) { msg("Reference failed: ${e.message}") }
    }

    fun importLut(uri: Uri, name: String) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { readCapped(it, 32 * 1024 * 1024) }.decodeToString()
            val lut = Lut.parseCube(name, text)
            val approx = Lut.approximate(lut)
            withContext(Dispatchers.Main) {
                lutApprox = approx
                addItem(lut)
                msg("LUT loaded (exact, preview only). Approximation error: ${"%.3f".format(approx.rmsError)}")
            }
        } catch (e: Exception) { msg("LUT import failed: ${e.message}") }
    }

    fun useLutApproximation() {
        val a = lutApprox ?: return
        update { p -> p.copy(stack = p.stack.filterNot { it is LutItem } + a.stack.map { it.duplicate() }) }
        lutApprox = null
        msg("Replaced LUT with approximate Alight Motion stack")
    }

    // ------------------------------------------------------------------ import / export
    fun importFile(uri: Uri, name: String) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { readCapped(it, 32 * 1024 * 1024) }
            val lower = name.lowercase()
            var report: CompatReport? = null
            val p = when {
                lower.endsWith(".ccpack") || lower.endsWith(".zip") -> CCForgeFormat.readPack(bytes)
                lower.endsWith(".ccforge") || lower.endsWith(".json") -> CCForgeFormat.read(bytes.decodeToString())
                else -> AlightMotion.import(bytes.decodeToString()).let { r -> report = r.report; AlightMotion.fixKeyframeTimes(r.project) }
            }
            withContext(Dispatchers.Main) {
                update { p }
                compat = report; libraryFile = null
                msg(report?.let { "Imported: ${it.percent}% compatible" } ?: "Imported ${p.name}")
            }
        } catch (e: Exception) { msg("Import failed: ${e.message}") }
    }

    /** Runs the full validation pipeline. Returns XML or null. */
    fun buildXml(): String? {
        val res = AlightMotion.export(project, effectiveStack, includeExperimental)
        sanity = Analysis.sanity(effectiveStack, project.canvas.width)
        issues = res.issues + sanity.map { Issue(Level.WARNING, "Render check: $it") }
        return res.xml
    }

    fun exportXml(uri: Uri) = write(uri) { buildXml()?.toByteArray() }
    fun exportCCForge(uri: Uri) = write(uri) { CCForgeFormat.write(project).toByteArray() }
    fun exportPack(uri: Uri) = write(uri) { CCForgeFormat.writePack(project, buildXml(), previewPng()) }

    fun shareFile(kind: String): File? {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val base = CCForgeFormat.safeName(project.name)
        return when (kind) {
            "xml" -> buildXml()?.let { File(dir, "$base.xml").apply { writeText(it) } }
            "ccforge" -> File(dir, "$base.ccforge").apply { writeText(CCForgeFormat.write(project)) }
            else -> File(dir, "$base.ccpack").apply { writeBytes(CCForgeFormat.writePack(project, buildXml(), previewPng())) }
        }.also { if (it == null) msg("Export blocked by validation errors — see the report") }
    }

    private fun previewPng(): ByteArray? = graded?.let { b ->
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun write(uri: Uri, data: () -> ByteArray?) {
        val bytes = data() ?: run { msg("Export blocked by validation errors — see the report"); return }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                msg("Exported ${bytes.size / 1024 + 1} KB")
            } catch (e: Exception) { msg("Export failed: ${e.message}") }
        }
    }

    // ------------------------------------------------------------------ library
    fun refreshLibrary() { libraryEntries = library.list() }
    fun saveToLibrary() {
        libraryFile = library.save(project, libraryFile)
        refreshLibrary(); msg("Saved “${project.name}”")
    }
    fun openFromLibrary(e: Library.Entry) { update { e.project }; libraryFile = e.file; compat = null }
    fun duplicateEntry(e: Library.Entry) { library.duplicate(e); refreshLibrary() }
    fun renameEntry(e: Library.Entry, n: String) { library.rename(e, n); refreshLibrary() }
    fun deleteEntry(e: Library.Entry) { library.delete(e); if (libraryFile == e.file) libraryFile = null; refreshLibrary() }

    fun msg(m: String) { viewModelScope.launch(Dispatchers.Main) { message = m } }

    // ------------------------------------------------------------------ bitmap helpers
    private fun decodeSampled(uri: Uri, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    private fun readCapped(input: java.io.InputStream, cap: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); require(out.size() <= cap) { "File too large" }
        }
        return out.toByteArray()
    }

    companion object {
        fun bitmapToImg(src: Bitmap, maxSide: Int): Img {
            val s = maxSide.toFloat() / max(src.width, src.height)
            val b = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(1), (src.height * s).toInt().coerceAtLeast(1), true) else src
            val sw = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
            val px = IntArray(sw.width * sw.height)
            sw.getPixels(px, 0, sw.width, 0, 0, sw.width, sw.height)
            return Img.fromArgb(px, sw.width, sw.height)
        }

        fun downscale(im: Img, maxSide: Int): Img {
            val s = maxSide.toFloat() / max(im.w, im.h)
            if (s >= 1f) return im
            val w = (im.w * s).toInt().coerceAtLeast(1); val h = (im.h * s).toInt().coerceAtLeast(1)
            val o = Img(w, h)
            for (y in 0 until h) for (x in 0 until w) {
                val si = (y * im.h / h) * im.w + (x * im.w / w); val di = y * w + x
                o.r[di] = im.r[si]; o.g[di] = im.g[si]; o.b[di] = im.b[si]
            }
            return o
        }
    }
}

fun Img.toBitmap(): Bitmap = Bitmap.createBitmap(toArgb(), w, h, Bitmap.Config.ARGB_8888)
