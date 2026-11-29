package com.universalconverter.app.tools.privacy

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.FormatSelector
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.OutFormat
import com.universalconverter.app.tools.ocr.OcrConfig
import com.universalconverter.app.tools.ocr.OcrEnginePicker
import com.universalconverter.app.tools.ocr.OcrRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun MaskScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cfg by remember { mutableStateOf(OcrConfig()) }
    var maskAadhaar by remember { mutableStateOf(true) }
    var maskPan by remember { mutableStateOf(true) }
    val autoBoxes = remember { mutableStateListOf<RectF>() }
    val manualBoxes = remember { mutableStateListOf<RectF>() }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    var canvasW by remember { mutableStateOf(1f) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2000) }
                if (bmp == null) status = "Could not load this image." else {
                    bitmap = bmp
                    autoBoxes.clear()
                    manualBoxes.clear()
                    status = ""
                }
            }
        }
    }

    val bmp = bitmap

    ToolScaffold(title = "Mask Aadhaar / PAN", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) {
            Text(if (bmp == null) "Choose card photo or scan" else "Change image")
        }

        if (bmp != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = maskAadhaar, onCheckedChange = { maskAadhaar = it })
                Text("Aadhaar / VID: hide all but the last 4 digits")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = maskPan, onCheckedChange = { maskPan = it })
                Text("PAN: hide the whole number")
            }
            OcrEnginePicker(cfg = cfg, onChange = { cfg = it })

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Looking for numbers…"
                    val config = cfg
                    val a = maskAadhaar
                    val p = maskPan
                    scope.launch {
                        val r = runCatching {
                            OcrRunner.lines(context, bmp, config, words = true, onStatus = { status = it })
                        }
                        r.onSuccess { items ->
                            val found = SensitiveFinder.find(items, a, p)
                            autoBoxes.clear()
                            autoBoxes.addAll(found.map {
                                val pad = max(3f, (it.height()) * 0.15f)
                                RectF(max(0f, it.left - pad), max(0f, it.top - pad), min(bmp.width.toFloat(), it.right + pad), min(bmp.height.toFloat(), it.bottom + pad))
                            })
                            status = if (found.isEmpty()) "No numbers found automatically. Draw boxes by hand below."
                            else "Hid ${found.size} area(s). Check them and add more by dragging on the image."
                        }.onFailure { status = it.message ?: "Recognition failed." }
                        busy = false
                    }
                }
            ) { Text("Find and hide automatically") }

            Text("Drag on the image to hide anything else by hand")
            val image = remember(bmp) { bmp.asImageBitmap() }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(bmp.width.toFloat() / bmp.height)
                    .onSizeChanged { s: IntSize -> canvasW = s.width.toFloat() }
                    .pointerInput(bmp) {
                        detectDragGestures(
                            onDragStart = { dragStart = it; dragNow = it },
                            onDrag = { change, _ -> change.consume(); dragNow = change.position },
                            onDragEnd = {
                                val s = dragStart
                                val e = dragNow
                                if (s != null && e != null) {
                                    val k = bmp.width / size.width.toFloat()
                                    val r = RectF(min(s.x, e.x) * k, min(s.y, e.y) * k, max(s.x, e.x) * k, max(s.y, e.y) * k)
                                    if (r.width() > 6f && r.height() > 6f) manualBoxes.add(r)
                                }
                                dragStart = null
                                dragNow = null
                            },
                            onDragCancel = { dragStart = null; dragNow = null }
                        )
                    }
            ) {
                drawImage(image = image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                val k = size.width / bmp.width
                (autoBoxes + manualBoxes).forEach {
                    drawRect(UiColor.Black, topLeft = Offset(it.left * k, it.top * k), size = Size(it.width() * k, it.height() * k))
                }
                val s = dragStart
                val e = dragNow
                if (s != null && e != null) {
                    drawRect(
                        UiColor.Red, topLeft = Offset(min(s.x, e.x), min(s.y, e.y)),
                        size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)), style = Stroke(2.dp.toPx())
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = manualBoxes.isNotEmpty(), onClick = { manualBoxes.removeAt(manualBoxes.lastIndex) }) { Text("Undo my box") }
                OutlinedButton(enabled = autoBoxes.isNotEmpty() || manualBoxes.isNotEmpty(), onClick = { autoBoxes.clear(); manualBoxes.clear() }) { Text("Clear all") }
            }

            Text("Save as")
            FormatSelector(selected = format, onSelect = { format = it }, options = listOf(OutFormat.JPG, OutFormat.PNG))
            Button(
                enabled = !busy && (autoBoxes.isNotEmpty() || manualBoxes.isNotEmpty()),
                onClick = {
                    busy = true
                    val boxes = (autoBoxes + manualBoxes).toList()
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) {
                            val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
                            val c = AndroidCanvas(out)
                            val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
                            boxes.forEach { c.drawRect(it, paint) }
                            val name = "masked_${FileUtils.timestamp()}.${format.ext}"
                            val saved = FileUtils.saveToDownloads(context, name, format.mime) {
                                out.compress(format.compressFormat(), 92, it)
                            }
                            if (saved != null) "Saved $name to Downloads/UniversalConverter. The hidden areas are permanently blacked out."
                            else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        }
                        status = msg
                        busy = false
                    }
                }
            ) { Text("Save masked image") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Always check the result before sharing. Automatic detection can miss numbers in blurry photos.")
    }
}
