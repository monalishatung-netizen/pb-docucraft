package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.LabeledSlider
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class BrushMode { ERASE, RESTORE }

private val bgOptions: List<Pair<String, Int?>> = listOf(
    "Transparent" to null,
    "White" to 0xFFFFFFFF.toInt(),
    "Blue" to 0xFF1976D2.toInt(),
    "Red" to 0xFFD32F2F.toInt(),
    "Gray" to 0xFFBDBDBD.toInt()
)

private fun DrawScope.drawChecker(cell: Float = 24f) {
    drawRect(Color(0xFFEEEEEE))
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(Color(0xFFCCCCCC), topLeft = Offset(x, y), size = Size(cell, cell))
            x += cell * 2
        }
        y += cell
        row++
    }
}

@Composable
fun BgEraseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var original by remember { mutableStateOf<Bitmap?>(null) }
    var working by remember { mutableStateOf<Bitmap?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var tolerance by remember { mutableFloatStateOf(40f) }
    var brushMode by remember { mutableStateOf(BrushMode.ERASE) }
    var brushSize by remember { mutableFloatStateOf(30f) }
    var bgColor by remember { mutableStateOf<Int?>(null) }
    var canvasW by remember { mutableFloatStateOf(1f) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var useAi by remember { mutableStateOf(true) }

    fun runAuto(src: Bitmap) {
        busy = true
        scope.launch {
            val aiOn = useAi
            var aiResult: Bitmap? = null
            if (aiOn) {
                status = if (AiBackgroundRemover.isReady(context)) "Removing background with AI…"
                else "Downloading the AI model (about 5 MB, one time)…"
                aiResult = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!AiBackgroundRemover.isReady(context)) {
                            val err = AiBackgroundRemover.download(context)
                            if (err != null) error(err)
                        }
                        AiBackgroundRemover.removeBackground(context, src)
                    }.getOrElse {
                        status = "AI unavailable (${it.message}). Used simple mode instead."
                        null
                    }
                }
            }
            val result = aiResult ?: withContext(Dispatchers.Default) {
                BackgroundRemover.autoRemove(src, tolerance.roundToInt())
            }
            if (aiResult != null) status = ""
            working = result
            version++
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 1600) }
                if (bmp == null) {
                    status = "Could not load this image."
                } else {
                    original = bmp
                    status = ""
                    runAuto(bmp)
                }
            }
        }
    }

    val paintAt by rememberUpdatedState<(Offset) -> Unit> { p ->
        val o = original
        val w = working
        if (o != null && w != null && canvasW > 0f) {
            val scale = w.width / canvasW
            val radius = brushSize / 100f * w.width * 0.12f
            BrushEngine.apply(o, w, p.x * scale, p.y * scale, radius, brushMode == BrushMode.ERASE)
            version++
        }
    }

    val orig = original
    val work = working

    ToolScaffold(title = "Background Erase & Clean", mode = ToolMode.ONLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }) {
            Text(if (orig == null) "Choose image" else "Change image")
        }

        if (orig != null) {
            Text("Auto removal method")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = useAi,
                    onClick = { useAi = true; runAuto(orig) },
                    label = { Text("AI (recommended)") }
                )
                FilterChip(
                    selected = !useAi,
                    onClick = { useAi = false; runAuto(orig) },
                    label = { Text("Simple (colour-based)") }
                )
            }
            if (!useAi) {
                LabeledSlider(
                    label = "Auto-remove tolerance: ${tolerance.roundToInt()}",
                    value = tolerance,
                    range = 5f..120f,
                    onChange = { tolerance = it },
                    onFinished = { runAuto(orig) }
                )
            }
            OutlinedButton(onClick = { runAuto(orig) }, enabled = !busy) {
                Text("Re-run auto remove (resets manual edits)")
            }
        }

        if (orig != null && work != null) {
            val image = remember(work) { work.asImageBitmap() }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = brushMode == BrushMode.ERASE,
                    onClick = { brushMode = BrushMode.ERASE },
                    label = { Text("Erase") }
                )
                FilterChip(
                    selected = brushMode == BrushMode.RESTORE,
                    onClick = { brushMode = BrushMode.RESTORE },
                    label = { Text("Restore") }
                )
            }
            LabeledSlider(
                label = "Brush size",
                value = brushSize,
                range = 5f..100f,
                onChange = { brushSize = it }
            )

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(orig.width.toFloat() / orig.height)
                    .onSizeChanged { s: IntSize -> canvasW = s.width.toFloat() }
                    .pointerInput(work) { detectTapGestures { paintAt(it) } }
                    .pointerInput(work) {
                        detectDragGestures(
                            onDragStart = { paintAt(it) },
                            onDrag = { change, _ ->
                                change.consume()
                                paintAt(change.position)
                            }
                        )
                    }
            ) {
                val v = version
                if (v >= 0) {
                    val bg = bgColor
                    if (bg == null) drawChecker() else drawRect(Color(bg))
                    drawImage(
                        image = image,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    )
                }
            }

            Text("Background for export")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                bgOptions.forEach { (label, color) ->
                    FilterChip(
                        selected = bgColor == color,
                        onClick = { bgColor = color },
                        label = { Text(label) }
                    )
                }
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val bg = bgColor
                        val uri = withContext(Dispatchers.IO) {
                            val exportBmp = if (bg == null) work else {
                                Bitmap.createBitmap(work.width, work.height, Bitmap.Config.ARGB_8888).also {
                                    val c = android.graphics.Canvas(it)
                                    c.drawColor(bg)
                                    c.drawBitmap(work, 0f, 0f, null)
                                }
                            }
                            FileUtils.saveToDownloads(
                                context, "bg_removed_${FileUtils.timestamp()}.png", "image/png"
                            ) { exportBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        }
                        status = if (uri != null) "Saved PNG to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        busy = false
                    }
                }
            ) { Text("Save PNG to Downloads") }
        }
        StatusText(if (busy && status.isBlank()) "Working…" else status)
    }
}
