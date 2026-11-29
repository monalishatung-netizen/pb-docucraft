package com.universalconverter.app.tools.scan

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.pdf.JpegPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private enum class ScanPageMode(val label: String) {
    A4("A4 pages"),
    MATCH("Match scan size")
}

private fun pageSizeFor(b: Bitmap, mode: ScanPageMode): Pair<Float, Float> = when (mode) {
    ScanPageMode.A4 -> if (b.width <= b.height) 595f to 842f else 842f to 595f
    ScanPageMode.MATCH -> {
        val k = 842f / max(b.width, b.height)
        (b.width * k) to (b.height * k)
    }
}

@Composable
fun ScanToPdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var corners by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var filter by remember { mutableStateOf(ScanFilter.COLOR_BOOST) }
    val pages = remember { mutableStateListOf<Bitmap>() }
    var pageMode by remember { mutableStateOf(ScanPageMode.A4) }
    var canvasW by remember { mutableFloatStateOf(1f) }
    var camUri by remember { mutableStateOf<Uri?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun load(uri: Uri) {
        scope.launch {
            busy = true
            val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2500) }
            if (bmp == null) {
                status = "Could not load this image."
            } else {
                val c = withContext(Dispatchers.Default) { DocumentScanner.detectCorners(bmp) }
                source = bmp
                corners = c.map { Offset(it.x, it.y) }
                status = ""
            }
            busy = false
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) load(u)
    }

    fun launchCamera() {
        val dir = File(context.cacheDir, "scan").apply { mkdirs() }
        val file = File(dir, "cap_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.converter.fileprovider", file)
        camUri = uri
        camera.launch(uri)
    }

    val scannerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val result = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val uris = result?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) {
                scope.launch {
                    busy = true
                    var added = 0
                    for (u in uris) {
                        val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, u, 2200) }
                        if (bmp != null) {
                            pages.add(bmp)
                            added++
                        }
                    }
                    status = "Added $added page(s) from the AI scanner."
                    busy = false
                }
            }
        }
    }

    fun launchAiScanner() {
        val act = context.findActivity()
        if (act == null) {
            status = "AI scanner needs an Activity context."
            return
        }
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(act)
            .addOnSuccessListener { sender -> scannerLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener {
                status = "Google AI scanner is not available on this device (${it.message}). Use Camera or Gallery below."
            }
    }

    val src = source

    ToolScaffold(title = "Auto Edge Scan to PDF", mode = ToolMode.ONLINE, onBack = onBack) {
        Button(onClick = { launchAiScanner() }, enabled = !busy) { Text("AI scanner (auto-crop, recommended)") }
        NoteText("Uses Google's on-device scanner (needs Google Play services). Camera/Gallery below use the built-in detector with draggable corners.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { launchCamera() }, enabled = !busy) { Text("Camera") }
            OutlinedButton(onClick = { gallery.launch("image/*") }, enabled = !busy) { Text("Gallery") }
        }

        if (src != null && corners.size == 4) {
            Text("Drag the 4 corner handles onto the paper corners.", style = MaterialTheme.typography.bodyMedium)

            val image = remember(src) { src.asImageBitmap() }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(src.width.toFloat() / src.height)
                    .onSizeChanged { s: IntSize -> canvasW = s.width.toFloat() }
                    .pointerInput(src) {
                        var active = -1
                        detectDragGestures(
                            onDragStart = { pos ->
                                val k = size.width / src.width.toFloat()
                                val reach = 56.dp.toPx()
                                var best = -1
                                var bestD = Float.MAX_VALUE
                                corners.forEachIndexed { i, c ->
                                    val d = (c * k - pos).getDistance()
                                    if (d < bestD) { bestD = d; best = i }
                                }
                                active = if (bestD <= reach) best else -1
                            },
                            onDrag = { change, delta ->
                                if (active >= 0) {
                                    change.consume()
                                    val k = size.width / src.width.toFloat()
                                    corners = corners.toMutableList().also {
                                        val cur = it[active]
                                        it[active] = Offset(
                                            (cur.x + delta.x / k).coerceIn(0f, src.width.toFloat()),
                                            (cur.y + delta.y / k).coerceIn(0f, src.height.toFloat())
                                        )
                                    }
                                }
                            },
                            onDragEnd = { active = -1 },
                            onDragCancel = { active = -1 }
                        )
                    }
            ) {
                drawImage(
                    image = image,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                )
                val k = size.width / src.width
                val pts = corners.map { it * k }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    lineTo(pts[3].x, pts[3].y)
                    close()
                }
                drawPath(path, Color(0x331E88E5))
                drawPath(path, Color(0xFF1E88E5), style = Stroke(width = 3.dp.toPx()))
                pts.forEach {
                    drawCircle(Color.White, radius = 14.dp.toPx(), center = it)
                    drawCircle(Color(0xFF1E88E5), radius = 11.dp.toPx(), center = it)
                }
            }

            OutlinedButton(onClick = {
                scope.launch {
                    val c = withContext(Dispatchers.Default) { DocumentScanner.detectCorners(src) }
                    corners = c.map { Offset(it.x, it.y) }
                }
            }) { Text("Auto-detect edges again") }

            Text("Scan filter")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScanFilter.entries.forEach { f ->
                    FilterChip(selected = f == filter, onClick = { filter = f }, label = { Text(f.label) })
                }
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    val pts = corners.map { PointF(it.x, it.y) }
                    scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            val flat = DocumentScanner.warp(src, pts)
                            DocumentScanner.applyFilter(flat, filter)
                        }
                        pages.add(result)
                        source = null
                        corners = emptyList()
                        status = "Page ${pages.size} added. Scan another page or create the PDF."
                        busy = false
                    }
                }
            ) { Text("Crop, straighten & add page") }
        }

        if (pages.isNotEmpty()) {
            Text("Pages (${pages.size})", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pages.forEachIndexed { index, bmp ->
                    Column {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Page ${index + 1}",
                            modifier = Modifier.height(120.dp)
                        )
                        Row {
                            IconButton(
                                enabled = index > 0,
                                onClick = { pages.add(index - 1, pages.removeAt(index)) }
                            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Move left") }
                            IconButton(onClick = { pages.removeAt(index) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove")
                            }
                            IconButton(
                                enabled = index < pages.lastIndex,
                                onClick = { pages.add(index + 1, pages.removeAt(index)) }
                            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Move right") }
                        }
                    }
                }
            }

            Text("PDF page size")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScanPageMode.entries.forEach { m ->
                    FilterChip(selected = m == pageMode, onClick = { pageMode = m }, label = { Text(m.label) })
                }
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    val snapshot = pages.toList()
                    val mode = pageMode
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val saved = FileUtils.saveToDownloads(
                                    context, "scan_${FileUtils.timestamp()}.pdf", "application/pdf"
                                ) { out ->
                                    JpegPdfWriter(context, 0.85f).use { writer ->
                                        snapshot.forEach { b ->
                                            val (pw, ph) = pageSizeFor(b, mode)
                                            writer.addPage(b, pw, ph)
                                        }
                                        writer.save(out)
                                    }
                                }
                                saved != null
                            }.getOrDefault(false)
                        }
                        status = if (ok) "Scan PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                        busy = false
                    }
                }
            ) { Text("Create PDF") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        StatusText(status)
        NoteText("Edge detection works best with a light page on a darker surface. If a corner is off, just drag it.")
    }
}
