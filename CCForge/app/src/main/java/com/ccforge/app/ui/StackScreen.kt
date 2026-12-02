@file:OptIn(ExperimentalMaterial3Api::class)

package com.ccforge.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ccforge.app.model.*
import com.ccforge.app.xml.AlightMotion

@Composable
fun StackScreen(vm: ForgeViewModel) {
    val stack = vm.project.stack
    val smartCount = vm.effectiveStack.size - stack.size
    var addMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("EFFECT STACK", fontSize = 12.sp, letterSpacing = 2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Box {
                FilledTonalButton(onClick = { addMenu = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
                DropdownMenu(addMenu, { addMenu = false }) {
                    EffectType.entries.forEach { t ->
                        DropdownMenuItem(text = { Text(t.label) }, onClick = { vm.addItem(EffectItem(t)); addMenu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("New adjustment layer") }, onClick = { vm.addItem(OverlayItem.adjustment()); addMenu = false })
                    DropdownMenuItem(text = { Text("Colour overlay layer") }, onClick = { vm.addItem(OverlayItem()); addMenu = false })
                    DropdownMenuItem(text = { Text("Vignette") }, onClick = { vm.addItem(VignetteItem()); addMenu = false })
                }
            }
        }
        if (stack.isEmpty()) {
            Text(
                "No effects yet. Tap Add, pick a preset, or use the Smart controls.",
                Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            itemsIndexed(stack, key = { _, it -> it.id }) { i, item ->
                val inLayer = item is EffectItem || item is RawEffectItem || item is LutItem
                val nested = inLayer && stack.subList(0, i).any { it is OverlayItem }
                Box(Modifier.padding(start = if (nested) 14.dp else 0.dp)) { StackCard(vm, item, i, stack.size) }
                Spacer(Modifier.height(8.dp))
            }
            if (smartCount > 0) item {
                Text(
                    "+ $smartCount Smart effect(s) applied after this stack — edit or bake them in the Smart tab.",
                    Modifier.padding(8.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun StackCard(vm: ForgeViewModel, item: StackItem, index: Int, count: Int) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val stepPx = with(LocalDensity.current) { 56.dp.toPx() }
    val warn = item is RawEffectItem || item is LutItem || (item is EffectItem && !item.type.verifiedEncoding) ||
        (item is OverlayItem && !item.blend.verified) || item is VignetteItem
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().then(
            if (item is RawEffectItem) Modifier.border(1.dp, Color(0xFFE0A040), RoundedCornerShape(12.dp)) else Modifier
        ),
    ) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Long-press and drag the handle to reorder (README §5: order is first-class data).
            var acc by remember { mutableFloatStateOf(0f) }
            Icon(
                Icons.Default.DragHandle, "Reorder",
                Modifier.padding(8.dp).pointerInput(item.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { acc = 0f; vm.checkpoint() },
                        onDrag = { ch, d ->
                            ch.consume(); acc += d.y
                            val cur = vm.project.stack.indexOfFirst { it.id == item.id }
                            if (acc > stepPx && cur < vm.project.stack.size - 1) { vm.moveNoUndo(cur, cur + 1); acc -= stepPx }
                            if (acc < -stepPx && cur > 0) { vm.moveNoUndo(cur, cur - 1); acc += stepPx }
                        },
                    )
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("%02d".format(index + 1), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            if (item is OverlayItem) Box(Modifier.size(14.dp).clip(CircleShape).background(Color(item.color)))
            if (item is OverlayItem) Spacer(Modifier.width(6.dp))
            Text(item.title, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1)
            if (warn) Icon(Icons.Default.Warning, "Needs verification", Modifier.size(16.dp), tint = Color(0xFFE0A040))
            Switch(checked = item.enabled, onCheckedChange = { vm.replaceItem(item.withEnabled(it)) }, modifier = Modifier.scale(0.8f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Move up") }, { vm.move(index, index - 1); menu = false }, enabled = index > 0, leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, null) })
                    DropdownMenuItem({ Text("Move down") }, { vm.move(index, index + 1); menu = false }, enabled = index < count - 1, leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, null) })
                    DropdownMenuItem({ Text("Duplicate") }, { vm.duplicateItem(item.id); menu = false }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) })
                    if (item is EffectItem) DropdownMenuItem({ Text("Reset") }, { vm.replaceItem(item.reset()); menu = false }, leadingIcon = { Icon(Icons.Default.Refresh, null) })
                    DropdownMenuItem({ Text("Delete") }, { vm.removeItem(item.id); menu = false }, leadingIcon = { Icon(Icons.Default.Delete, null) })
                }
            }
        }
        if (expanded) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            when (item) {
                is EffectItem -> EffectEditor(vm, item)
                is OverlayItem -> OverlayEditor(vm, item)
                is VignetteItem -> VignetteEditor(vm, item)
                is RawEffectItem -> RawEffectEditor(vm, item)
                is RawLayerItem -> Note("This layer came from the imported XML and isn't a colour grade. It is preserved verbatim on export.")
                is LutItem -> LutEditor(vm, item)
            }
        }
    }
}

@Composable
fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, fontSize = 12.sp, color = color, modifier = Modifier.padding(vertical = 4.dp))

/** Slider that records a single undo checkpoint per drag. */
@Composable
fun ParamSlider(
    vm: ForgeViewModel, label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, percent: Boolean = false,
    onKeyframes: (() -> Unit)? = null, keyframed: Boolean = false,
) {
    var dragging by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), fontSize = 13.sp)
        Slider(
            value = value.coerceIn(range), valueRange = range,
            onValueChange = { if (!dragging) { vm.checkpoint(); dragging = true }; onChange(it) },
            onValueChangeFinished = { dragging = false },
            modifier = Modifier.weight(1f),
        )
        Text(if (percent) "${(value * 100).toInt()}%" else AlightMotion.f(value), Modifier.width(48.dp), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        if (onKeyframes != null) IconButton(onClick = onKeyframes, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Timeline, "Keyframes", tint = if (keyframed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EffectEditor(vm: ForgeViewModel, e: EffectItem) {
    var kfParam by remember { mutableStateOf<ParamDef?>(null) }
    if (!e.type.verifiedEncoding) Note("⚠ The Alight Motion property encoding for this effect is not verified yet. Test the exported XML in Alight Motion.", Color(0xFFE0A040))
    for (d in e.type.params) {
        val hasKf = (e.keyframes[d.key]?.size ?: 0) > 0
        ParamSlider(
            vm, d.label, if (hasKf) e.valueAt(d.key, vm.playhead) else e.v(d.key), d.min..d.max,
            onChange = { v ->
                val kf = e.keyframes[d.key]
                if (kf.isNullOrEmpty()) vm.replaceItem(e.set(d.key, v), record = false)
                else { // editing with keyframes: set/replace keyframe at playhead
                    val t = vm.playhead
                    val list = kf.filterNot { kotlin.math.abs(it.t - t) < 0.05f } + Keyframe(t, v, kf.minByOrNull { kotlin.math.abs(it.t - t) }?.easing ?: Easing.LINEAR)
                    vm.replaceItem(e.copy(keyframes = e.keyframes + (d.key to list.sortedBy { it.t })), record = false)
                }
            },
            onKeyframes = if (d.component < 0) ({ kfParam = d }) else null,
            keyframed = hasKf,
        )
    }
    for (c in e.type.colors) {
        ColorEditor(c.label, e.colors[c.key] ?: c.default) { vm.replaceItem(e.copy(colors = e.colors + (c.key to it)), record = false) }
    }
    kfParam?.let { d -> KeyframeDialog(vm, e, d) { kfParam = null } }
}

/** Keyframe editor (README §28–29). */
@Composable
private fun KeyframeDialog(vm: ForgeViewModel, e0: EffectItem, d: ParamDef, onDismiss: () -> Unit) {
    val e = vm.project.stack.firstOrNull { it.id == e0.id } as? EffectItem ?: e0
    val kfs = e.keyframes[d.key].orEmpty().sortedBy { it.t }
    fun save(list: List<Keyframe>) = vm.replaceItem(e.copy(keyframes = if (list.isEmpty()) e.keyframes - d.key else e.keyframes + (d.key to list.sortedBy { it.t })))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { if (kfs.isNotEmpty()) TextButton(onClick = { save(emptyList()) }) { Text("Clear all") } },
        title = { Text("${d.label} keyframes") },
        text = {
            Column {
                Note("Keyframes animate this parameter over the timeline. Times are in seconds from the CC's start.")
                kfs.forEachIndexed { i, k ->
                    var easeMenu by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("%.2fs".format(k.t), Modifier.width(56.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        Text(AlightMotion.f(k.v), Modifier.width(56.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { easeMenu = true }) { Text(k.easing.label, fontSize = 12.sp) }
                            DropdownMenu(easeMenu, { easeMenu = false }) {
                                Easing.entries.forEach { ez ->
                                    DropdownMenuItem({ Text(ez.label) }, { save(kfs.toMutableList().also { it[i] = k.copy(easing = ez) }); easeMenu = false })
                                }
                            }
                        }
                        IconButton(onClick = { save(kfs.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    val t = vm.playhead
                    save(kfs.filterNot { kotlin.math.abs(it.t - t) < 0.05f } + Keyframe(t, e.valueAt(d.key, t)))
                }) { Text("Add keyframe at %.2fs".format(vm.playhead)) }
                Note("Tip: move the playhead, then drag the slider — it edits the keyframe at the playhead.")
            }
        },
    )
}

@Composable
private fun OverlayEditor(vm: ForgeViewModel, o: OverlayItem) {
    var blendMenu by remember { mutableStateOf(false) }
    Note("A layer, as in real Alight Motion CCs. The effects below it (up to the next layer) run inside it. The result is mixed over the layers beneath using the blend mode and opacity.")
    ParamSlider(vm, "Fill", o.fill, 0f..1f, { vm.replaceItem(o.copy(fill = it), record = false) }, percent = true)
    Note("Fill 0% = pure adjustment layer (lift fill 0). 100% = solid colour.")
    ColorEditor("Color", o.color) { vm.replaceItem(o.copy(color = it), record = false) }
    ParamSlider(vm, "Opacity", o.opacity, 0f..1f, { vm.replaceItem(o.copy(opacity = it), record = false) }, percent = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Blend mode", Modifier.width(92.dp), fontSize = 13.sp)
        Box {
            OutlinedButton(onClick = { blendMenu = true }) { Text(o.blend.label + if (o.blend.verified) "" else "  (unverified)") }
            DropdownMenu(blendMenu, { blendMenu = false }) {
                BlendMode.entries.forEach { b ->
                    DropdownMenuItem(
                        text = { Text(b.label + if (b.verified) "  ✓" else "  (unverified)") },
                        onClick = { vm.replaceItem(o.copy(blend = b)); blendMenu = false },
                    )
                }
            }
        }
    }
    if (!o.blend.verified) Note("Only modes seen in real Alight Motion CCs are marked ✓. Others are previewed but may not map 1:1.", Color(0xFFE0A040))
}

@Composable
private fun VignetteEditor(vm: ForgeViewModel, v: VignetteItem) {
    Note("Vignette export is experimental — enable “Include experimental” in Project → Export.", Color(0xFFE0A040))
    ParamSlider(vm, "Amount", v.amount, 0f..1f, { vm.replaceItem(v.copy(amount = it), record = false) })
    ParamSlider(vm, "Softness", v.softness, 0f..1f, { vm.replaceItem(v.copy(softness = it), record = false) })
    ParamSlider(vm, "Size", v.size, 0.1f..1.4f, { vm.replaceItem(v.copy(size = it), record = false) })
    ParamSlider(vm, "Roundness", v.roundness, 0f..1f, { vm.replaceItem(v.copy(roundness = it), record = false) })
}

@Composable
private fun RawEffectEditor(vm: ForgeViewModel, r: RawEffectItem) {
    Note("⚠ Unsupported effect: ${r.effectId.substringAfterLast('.')}", Color(0xFFE0A040))
    Note("This effect exists in the imported project but CC Forge cannot currently edit or preview it.")
    for (p in r.node.children.take(20)) {
        val name = p.attrs["name"] ?: p.name
        Text("$name = ${p.attrs["value"] ?: "(${p.children.size} keyframes)"}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = r.enabled, onClick = { vm.replaceItem(r.withEnabled(true)) }, label = { Text("Preserve on export") })
        FilterChip(selected = false, onClick = { vm.removeItem(r.id) }, label = { Text("Remove") })
    }
}

@Composable
private fun LutEditor(vm: ForgeViewModel, l: LutItem) {
    Note("Exact LUT representation — preview only. Alight Motion can't load LUTs from XML, so export needs the approximate stack.")
    ParamSlider(vm, "Strength", l.strength, 0f..1f, { vm.replaceItem(l.copy(strength = it), record = false) }, percent = true)
    vm.lutApprox?.let { a ->
        Note("Approximate Alight Motion representation: ColorTune + Saturation (RMS error ${"%.3f".format(a.rmsError)}). Not an exact equivalent.")
        Button(onClick = vm::useLutApproximation) { Text("Replace with approximation") }
    }
}

/** Compact HSV colour editor with hex input. */
@Composable
fun ColorEditor(label: String, argb: Int, onChange: (Int) -> Unit) {
    val hsv = remember(argb) { FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) } }
    var hex by remember(argb) { mutableStateOf("%06X".format(argb and 0xFFFFFF)) }
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(92.dp), fontSize = 13.sp)
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(Color(argb)))
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                hex, { s ->
                    hex = s.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                    if (hex.length == 6) onChange((0xFF000000 or hex.toLong(16)).toInt())
                },
                prefix = { Text("#") }, singleLine = true, modifier = Modifier.width(140.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
        }
        fun emit(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) =
            onChange(android.graphics.Color.HSVToColor(0xFF, floatArrayOf(h, s, v)))
        MiniSlider("Hue", hsv[0], 0f..360f) { emit(h = it) }
        MiniSlider("Sat", hsv[1], 0f..1f) { emit(s = it) }
        MiniSlider("Value", hsv[2], 0f..1f) { emit(v = it) }
    }
}

@Composable
private fun MiniSlider(label: String, v: Float, range: ClosedFloatingPointRange<Float>, on: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(92.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(v, on, valueRange = range, modifier = Modifier.weight(1f).height(28.dp))
    }
}
