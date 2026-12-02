@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.ccforge.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ccforge.app.engine.Analysis
import com.ccforge.app.engine.Presets
import com.ccforge.app.format.Library
import com.ccforge.app.model.*
import com.ccforge.app.xml.Level
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
private fun SectionTitle(t: String) =
    Text(t.uppercase(), fontSize = 12.sp, letterSpacing = 2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))

// =====================================================================  SMART
@Composable
fun SmartScreen(vm: ForgeViewModel) {
    val s = vm.project.smart
    var count by remember { mutableIntStateOf(6) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SectionTitle("Grading intents")
        Note("High-level controls that drive several effects at once. They're applied after your stack.")
        IntentSlider(vm, "Darkness", s.darkness) { s.copy(darkness = it) }
        IntentSlider(vm, "Cinematic", s.cinematic) { s.copy(cinematic = it) }
        IntentSlider(vm, "Vibrance", s.vibrance) { s.copy(vibrance = it) }
        IntentSlider(vm, "Cold", s.cold) { s.copy(cold = it) }
        IntentSlider(vm, "Warm", s.warm) { s.copy(warm = it) }
        IntentSlider(vm, "Moody", s.moody) { s.copy(moody = it) }
        IntentSlider(vm, "Crisp", s.crisp) { s.copy(crisp = it) }
        IntentSlider(vm, "Soft", s.soft) { s.copy(soft = it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Highlight protection", fontSize = 14.sp)
                Note("Darken shadows and midtones and partly keep highlights, so the image doesn't turn muddy.")
            }
            Switch(s.protectHighlights, { vm.setSmart(s.copy(protectHighlights = it), record = true) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::bakeSmart, enabled = !s.isZero) { Text("Bake into stack") }
            OutlinedButton(onClick = { vm.setSmart(SmartControls(), record = true) }, enabled = !s.isZero) { Text("Reset") }
        }

        SectionTitle("Preset variations")
        Note("Makes controlled variations of the current CC (contrast ±10%, saturation ±8%, temperature ±12%, shadows ±10%, overlay opacity ±5%).")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Count", fontSize = 13.sp)
            listOf(4, 6, 8, 12).forEach { n ->
                FilterChip(count == n, { count = n }, { Text("$n") }, Modifier.padding(start = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { vm.generateVariations(count) }) { Text("Generate") }
        }
        if (vm.variations.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            items(vm.variations, key = { it.first }) { (name, stack) ->
                Column(Modifier.width(132.dp)) {
                    Thumb(vm.variationThumbs[name], name, false) { vm.applyStack(name, stack) }
                    TextButton(onClick = { vm.saveVariation(name, stack) }) { Text("Save", fontSize = 12.sp) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun IntentSlider(vm: ForgeViewModel, label: String, v: Float, set: (Float) -> SmartControls) =
    ParamSlider(vm, label, v, 0f..1f, { vm.setSmart(set(it)) }, percent = true)

@Composable
private fun Thumb(bmp: android.graphics.Bitmap?, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
        ) {
            bmp?.let { Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: CircularProgressIndicator(Modifier.size(20.dp).align(Alignment.Center), strokeWidth = 2.dp)
        }
        Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(4.dp))
    }
}

// =====================================================================  PRESETS + LIBRARY
@Composable
fun PresetsScreen(vm: ForgeViewModel) {
    var cat by remember { mutableStateOf("All") }
    var renaming by remember { mutableStateOf<Library.Entry?>(null) }
    val ctx = LocalContext.current
    val list = Presets.all.filter { cat == "All" || it.category == cat }
    LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Presets.categories.forEach { c -> FilterChip(cat == c, { cat = c }, { Text(c, fontSize = 12.sp) }) }
            }
        }
        item {
            Thumb(vm.thumbnails["Original"], "Original", vm.project.stack.isEmpty()) { vm.applyStack("Untitled CC", emptyList()) }
        }
        items(list, key = { it.name }) { p ->
            Thumb(vm.thumbnails[p.name], p.name, vm.project.name == p.name) { vm.applyPreset(p) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("My CCs (${vm.libraryEntries.size})") }
        if (vm.libraryEntries.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Note("Saved CCs appear here. Use the save icon in the top bar.") }
        items(vm.libraryEntries, key = { it.file.name }, span = { GridItemSpan(maxLineSpan) }) { e ->
            LibraryRow(e, onOpen = { vm.openFromLibrary(e) }, onDuplicate = { vm.duplicateEntry(e) }, onRename = { renaming = e },
                onDelete = { vm.deleteEntry(e) }, onShare = { share(ctx, e.file) })
        }
    }
    renaming?.let { e ->
        var name by remember(e) { mutableStateOf(e.project.name) }
        AlertDialog(onDismissRequest = { renaming = null },
            confirmButton = { TextButton(onClick = { vm.renameEntry(e, name); renaming = null }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
            title = { Text("Rename CC") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) })
    }
}

@Composable
private fun LibraryRow(e: Library.Entry, onOpen: () -> Unit, onDuplicate: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onShare: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val p = e.project
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, fontWeight = FontWeight.SemiBold)
                Text("v${p.version} · ${p.author} · ${p.category} · Alight Motion 5.x", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Modified ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.modified))} · ${p.stack.size} items",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Open") }, { onOpen(); menu = false })
                    DropdownMenuItem({ Text("Duplicate") }, { onDuplicate(); menu = false })
                    DropdownMenuItem({ Text("Rename") }, { onRename(); menu = false })
                    DropdownMenuItem({ Text("Share .ccforge") }, { onShare(); menu = false })
                    DropdownMenuItem({ Text("Delete") }, { onDelete(); menu = false })
                }
            }
        }
    }
}

fun share(ctx: android.content.Context, file: java.io.File) {
    val uri = FileProvider.getUriForFile(ctx, "com.ccforge.app.files", file.let {
        // FileProvider only exposes cache/share/, so copy library files there first.
        if (it.parentFile?.name == "share") it
        else java.io.File(ctx.cacheDir, "share").apply { mkdirs() }.let { d -> it.copyTo(java.io.File(d, it.name), overwrite = true) }
    })
    val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Share CC"))
}

// =====================================================================  SCOPES
@Composable
fun ScopesScreen(vm: ForgeViewModel) {
    var mode by remember { mutableStateOf("Histogram") }
    val img = vm.gradedImg
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("Histogram", "Waveform", "Parade", "Vectorscope").forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m, fontSize = 12.sp) }) }
        }
        if (img == null) { CircularProgressIndicator(); return@Column }
        when (mode) {
            "Histogram" -> {
                val h by produceState<Array<IntArray>?>(null, img) { value = withContext(Dispatchers.Default) { Analysis.histogram(img) } }
                h?.let { Histogram(it) }
                Note("RGB channels and luminance (white). Spikes at either edge mean clipped shadows or highlights.")
            }
            else -> {
                val px by produceState<Pair<IntArray, Int>?>(null, img, mode) {
                    value = withContext(Dispatchers.Default) {
                        when (mode) {
                            "Waveform" -> Analysis.waveform(img) to 256
                            "Parade" -> Analysis.parade(img) to 384
                            else -> Analysis.vectorscope(img) to 200
                        }
                    }
                }
                px?.let { (data, w) ->
                    val bmp = remember(data) { android.graphics.Bitmap.createBitmap(data, w, data.size / w, android.graphics.Bitmap.Config.ARGB_8888) }
                    Image(bmp.asImageBitmap(), mode, Modifier.fillMaxWidth().aspectRatio(w.toFloat() / (data.size / w)).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.FillBounds)
                }
                Note(when (mode) {
                    "Waveform" -> "Brightness distribution across the frame (left to right). Top = white, bottom = black."
                    "Parade" -> "R, G and B waveforms side by side. If they don't line up, the image has a colour cast."
                    else -> "Hue and saturation. Distance from the centre = saturation. The orange line is the skin-tone line."
                })
            }
        }
    }
}

@Composable
private fun Histogram(h: Array<IntArray>) {
    val colors = listOf(Color(0xFFFF5050), Color(0xFF50E050), Color(0xFF5090FF), Color.White)
    Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0A0A0E))) {
        val maxV = h.take(3).maxOf { a -> a.drop(1).dropLast(1).maxOrNull() ?: 1 }.coerceAtLeast(1).toFloat()
        h.forEachIndexed { c, bins ->
            val path = Path().apply {
                moveTo(0f, size.height)
                for (i in 0..255) lineTo(i / 255f * size.width, size.height - (bins[i] / maxV).coerceAtMost(1f) * size.height * 0.95f)
                lineTo(size.width, size.height)
            }
            if (c < 3) drawPath(path, colors[c].copy(alpha = 0.28f))
            drawPath(path, colors[c].copy(alpha = if (c == 3) 0.9f else 0.7f), style = Stroke(1.5f))
        }
        for (q in 1..3) drawLine(Color.White.copy(alpha = .08f), Offset(size.width * q / 4, 0f), Offset(size.width * q / 4, size.height))
    }
}

// =====================================================================  PROJECT: metadata, canvas, timeline, import/export, reports
@Composable
fun ProjectScreen(vm: ForgeViewModel) {
    val ctx = LocalContext.current
    val p = vm.project
    fun nameOf(uri: Uri): String = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: uri.lastPathSegment ?: "file"

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importFile(u, nameOf(u)) } }
    val refPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::matchReference) }
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importLut(u, nameOf(u).removeSuffix(".cube")) } }
    val exportXml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { it?.let(vm::exportXml) }
    val exportForge = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportCCForge) }
    val exportPack = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::exportPack) }
    val base = com.ccforge.app.format.CCForgeFormat.safeName(p.name)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SectionTitle("CC details")
        TextRow("Name", p.name) { v -> vm.update(false) { it.copy(name = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { TextRow("Version", p.version) { v -> vm.update(false) { it.copy(version = v) } } }
            Box(Modifier.weight(1f)) { TextRow("Category", p.category) { v -> vm.update(false) { it.copy(category = v) } } }
        }
        TextRow("Author", p.author) { v -> vm.update(false) { it.copy(author = v) } }
        val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        Note("Created ${df.format(Date(p.created))} · Modified ${df.format(Date(p.modified))} · Target: Alight Motion 5.x")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::saveToLibrary) { Icon(Icons.Default.Save, null); Spacer(Modifier.width(6.dp)); Text("Save to library") }
            OutlinedButton(onClick = vm::newProject) { Text("New CC") }
        }

        SectionTitle("Canvas")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CANVAS_PRESETS.forEach { (label, c) -> FilterChip(p.canvas == c, { vm.update { it.copy(canvas = c) } }, { Text(label, fontSize = 12.sp) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Width", p.canvas.width.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.let { n -> vm.update(false) { it.copy(canvas = it.canvas.copy(width = n)) } } }
            NumField("Height", p.canvas.height.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.let { n -> vm.update(false) { it.copy(canvas = it.canvas.copy(height = n)) } } }
            NumField("FPS", p.canvas.fps.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.let { n -> vm.update(false) { it.copy(canvas = it.canvas.copy(fps = n)) } } }
        }

        SectionTitle("Timeline")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Duration (s)", (p.durationMs / 1000f).toString(), Modifier.weight(1f)) { v -> v.toFloatOrNull()?.let { s -> vm.update(false) { it.copy(durationMs = (s * 1000).toLong(), endMs = minOf(it.endMs, (s * 1000).toLong()).coerceAtLeast(1)) } } }
            NumField("Start (s)", (p.startMs / 1000f).toString(), Modifier.weight(1f)) { v -> v.toFloatOrNull()?.let { s -> vm.update(false) { it.copy(startMs = (s * 1000).toLong()) } } }
            NumField("End (s)", (p.endMs / 1000f).toString(), Modifier.weight(1f)) { v -> v.toFloatOrNull()?.let { s -> vm.update(false) { it.copy(endMs = (s * 1000).toLong()) } } }
        }

        SectionTitle("Import")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { importer.launch(arrayOf("*/*")) }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text(".xml / .ccforge / .ccpack") }
            OutlinedButton(onClick = { refPicker.launch("image/*") }) { Text("Match reference image") }
            OutlinedButton(onClick = { lutPicker.launch(arrayOf("*/*")) }) { Text("Import .cube LUT") }
        }
        Note("Reference matching estimates the colour grade from image statistics. It can't copy lighting, compositing, masks or object-specific grading.")
        vm.compat?.let { CompatCard(it) }

        SectionTitle("Export")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Include experimental items", fontSize = 14.sp)
                Note("Adds vignette layers. Unverified blend modes and encodings are always flagged.")
            }
            Switch(vm.includeExperimental, { vm.includeExperimental = it })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.buildXml() }) { Text("Validate") }
            Button(onClick = { if (vm.buildXml() != null) exportXml.launch("$base.xml") }) { Text("Export XML") }
            Button(onClick = { exportForge.launch("$base.ccforge") }) { Text(".ccforge") }
            Button(onClick = { if (vm.buildXml() != null) exportPack.launch("$base.ccpack") }) { Text(".ccpack") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("xml" to "Share XML", "ccforge" to "Share .ccforge", "ccpack" to "Share pack").forEach { (k, label) ->
                TextButton(onClick = { vm.shareFile(k)?.let { share(ctx, it) } }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(4.dp)); Text(label) }
            }
        }
        if (vm.issues.isNotEmpty()) {
            SectionTitle("Validation report")
            vm.issues.forEach { i ->
                val (icon, col) = when (i.level) {
                    Level.ERROR -> "✕" to MaterialTheme.colorScheme.error
                    Level.WARNING -> "⚠" to Color(0xFFE0A040)
                    Level.INFO -> "✓" to MaterialTheme.colorScheme.secondary
                }
                Text("$icon  ${i.message}", color = col, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        SectionTitle("How to use in Alight Motion")
        Note("1. Export XML.  2. Open it with Alight Motion (Import project / XML).  3. Copy the CC layer onto your video, or put your clip underneath it.\nCC Forge only produces effects it has seen in real Alight Motion CCs. Anything marked ⚠ should be test-imported once before you rely on it.")
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun CompatCard(r: com.ccforge.app.xml.CompatReport) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            Text("CC ANALYSIS", fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Text("${r.application} · version ${r.version}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            val ok = MaterialTheme.colorScheme.secondary; val warn = Color(0xFFE0A040)
            Text("✓ ${r.supportedEffects} supported effects", color = ok, fontSize = 13.sp)
            Text("✓ ${r.supportedProperties} supported properties", color = ok, fontSize = 13.sp)
            Text("✓ ${r.blendModes.size} blend modes (${r.blendModes.joinToString()})", color = ok, fontSize = 13.sp)
            if (r.preservedLayers > 0) Text("• ${r.preservedLayers} other layers preserved verbatim", fontSize = 13.sp)
            if (r.unsupportedEffects.isNotEmpty()) Text("⚠ ${r.unsupportedEffects.size} unsupported effect(s): ${r.unsupportedEffects.joinToString()}", color = warn, fontSize = 13.sp)
            if (r.unknownProperties.isNotEmpty()) Text("⚠ ${r.unknownProperties.size} unknown propert(ies): ${r.unknownProperties.joinToString()}", color = warn, fontSize = 13.sp)
            if (r.unknownBlendModes.isNotEmpty()) Text("⚠ Unknown blend modes: ${r.unknownBlendModes.joinToString()}", color = warn, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Text("Compatibility: ${r.percent}%", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun TextRow(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier, onCommit: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        text, { text = it; onCommit(it) }, label = { Text(label, fontSize = 11.sp) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
