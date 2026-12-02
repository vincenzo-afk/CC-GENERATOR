@file:OptIn(ExperimentalMaterial3Api::class)

package com.ccforge.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ccforge.app.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ForgeTheme { ForgeApp(viewModel()) } }
    }
}

val Accent = Color(0xFF8B7CFF)

@Composable
fun ForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.White,
            secondary = Color(0xFF5EC8E5), background = Color(0xFF0E0E12),
            surface = Color(0xFF16161C), surfaceVariant = Color(0xFF22222B),
            onSurface = Color(0xFFECECF1), onSurfaceVariant = Color(0xFFA4A4B3),
            error = Color(0xFFFF6B6B),
        ),
        content = content,
    )
}

enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    EDIT("Stack", Icons.Default.Tune),
    SMART("Smart", Icons.Default.Bolt),
    PRESETS("Presets", Icons.Default.Palette),
    SCOPES("Scopes", Icons.Default.ShowChart),
    PROJECT("Project", Icons.Default.Folder),
}

@Composable
fun ForgeApp(vm: ForgeViewModel) {
    var tab by remember { mutableStateOf(Tab.EDIT) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        vm.message?.let { snack.showSnackbar(it); vm.message = null }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("CC FORGE", fontSize = 12.sp, color = Accent, letterSpacing = 3.sp)
                        Text(vm.project.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp)
                    }
                },
                actions = {
                    IconButton(onClick = vm::undo, enabled = vm.canUndo()) { Icon(Icons.Default.Undo, "Undo") }
                    IconButton(onClick = vm::redo, enabled = vm.canRedo()) { Icon(Icons.Default.Redo, "Redo") }
                    IconButton(onClick = vm::saveToLibrary) { Icon(Icons.Default.Save, "Save to library") }
                    IconButton(onClick = { tab = Tab.PROJECT }) { Icon(Icons.Default.Upload, "Export") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab != Tab.PROJECT) {
                PreviewPanel(vm)
                TimelineBar(vm)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    Tab.EDIT -> StackScreen(vm)
                    Tab.SMART -> SmartScreen(vm)
                    Tab.PRESETS -> PresetsScreen(vm)
                    Tab.SCOPES -> ScopesScreen(vm)
                    Tab.PROJECT -> ProjectScreen(vm)
                }
            }
        }
    }
}

/** Original | Graded split view with a draggable before/after divider (README §9). */
@Composable
fun PreviewPanel(vm: ForgeViewModel) {
    val orig = vm.original; val graded = vm.graded
    val aspect = orig?.let { it.width.toFloat() / it.height } ?: (16f / 9f)
    Box(
        Modifier.fillMaxWidth().heightIn(max = 250.dp).padding(horizontal = 12.dp).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier.aspectRatio(aspect)
                .pointerInput(Unit) { detectDragGestures { ch, _ -> vm.split = (ch.position.x / size.width).coerceIn(0f, 1f) } }
                .pointerInput(Unit) { detectTapGestures { vm.split = (it.x / size.width).coerceIn(0f, 1f) } }
        ) {
            val dst = IntSize(size.width.toInt(), size.height.toInt())
            graded?.let { drawImage(it.asImageBitmap(), dstOffset = IntOffset.Zero, dstSize = dst) }
            orig?.let { o ->
                clipRect(right = size.width * vm.split) { drawImage(o.asImageBitmap(), dstOffset = IntOffset.Zero, dstSize = dst) }
            }
            val x = size.width * vm.split
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
            drawCircle(Color.White, 14f, Offset(x, size.height / 2))
        }
        Text("ORIGINAL", Modifier.align(Alignment.TopStart).padding(6.dp), fontSize = 10.sp, color = Color.White.copy(alpha = .8f))
        Text("CC", Modifier.align(Alignment.TopEnd).padding(6.dp), fontSize = 10.sp, color = Color.White.copy(alpha = .8f))
    }
}

@Composable
fun TimelineBar(vm: ForgeViewModel) {
    val p = vm.project
    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::loadImage) }
    val vidPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::loadVideo) }
    val dur = p.durationMs / 1000f
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { imgPicker.launch("image/*") }) { Icon(Icons.Default.Image, "Load image") }
        IconButton(onClick = { vidPicker.launch("video/*") }) { Icon(Icons.Default.Movie, "Load video") }
        IconButton(onClick = vm::togglePlay) { Icon(if (vm.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play") }
        Slider(
            value = vm.playhead.coerceIn(0f, dur), onValueChange = vm::setPlayheadSec,
            valueRange = 0f..dur.coerceAtLeast(0.1f), modifier = Modifier.weight(1f),
        )
        Text("%.1fs".format(vm.playhead), fontSize = 12.sp, modifier = Modifier.width(42.dp))
    }
}
