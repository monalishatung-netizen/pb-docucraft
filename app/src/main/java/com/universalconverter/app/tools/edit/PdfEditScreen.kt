package com.universalconverter.app.tools.edit

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.pdf.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private const val DISPLAY_SCALE = 2f

@Composable
fun PdfEditScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var pageCount by remember { mutableIntStateOf(0) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var allLines by remember { mutableStateOf<Map<Int, List<TextLine>>>(emptyMap()) }
    var pageBmp by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    val edits = remember { mutableStateMapOf<String, String>() }
    var editing by remember { mutableStateOf<TextLine?>(null) }
    var flatten by remember { mutableStateOf(false) }
    var canvasW by remember { mutableFloatStateOf(1f) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun editsFor(page: Int?): List<LineEdit> = edits.entries.mapNotNull { (k, v) ->
        val parts = k.split(":")
        val p = parts[0].toInt()
        if (page != null && p != page) null else LineEdit(p, parts[1].toInt(), v)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Reading text…"
                val result = withContext(Dispatchers.IO) { runCatching { PdfTextExtractor.load(context, uri) } }
                result.onSuccess { loaded ->
                    pdfUri = uri
                    pdfName = FileUtils.displayName(context, uri)
                    pageCount = loaded.pageCount
                    allLines = loaded.lines
                    pageIndex = 0
                    edits.clear()
                    preview = null
                    status = if (loaded.lines.isEmpty())
                        "No editable text found. This looks like a scanned PDF — run OCR first (Handwritten → Typed PDF)."
                    else "Tap any line on the page to edit it."
                }.onFailure { status = "Could not read this PDF: ${it.message}" }
                busy = false
            }
        }
    }

    LaunchedEffect(pdfUri, pageIndex) {
        val u = pdfUri ?: return@LaunchedEffect
        preview = null
        pageBmp = withContext(Dispatchers.IO) {
            runCatching { PdfEngine.renderPageBitmap(context, u, pageIndex, DISPLAY_SCALE) }.getOrNull()
        }
    }

    ToolScaffold(title = "Edit PDF Text", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }

        val uri = pdfUri
        val shown = preview ?: pageBmp
        if (uri != null && shown != null) {
            Text("$pdfName — page ${pageIndex + 1} / $pageCount", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = pageIndex > 0 && !busy, onClick = { pageIndex-- }) { Text("Previous") }
                OutlinedButton(enabled = pageIndex < pageCount - 1 && !busy, onClick = { pageIndex++ }) { Text("Next") }
            }

            val image = remember(shown) { shown.asImageBitmap() }
            val lines = allLines[pageIndex].orEmpty()
            val isPreview = preview != null

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(shown.width.toFloat() / shown.height)
                    .onSizeChanged { s: IntSize -> canvasW = s.width.toFloat() }
                    .pointerInput(pageIndex, allLines, isPreview) {
                        detectTapGestures { pos ->
                            if (isPreview) return@detectTapGestures
                            val kc = size.width / ((pageBmp?.width ?: 1) / DISPLAY_SCALE)
                            val px = pos.x / kc
                            val py = pos.y / kc
                            var best: TextLine? = null
                            var bestD = Float.MAX_VALUE
                            for (l in lines) {
                                val dx = max(max(l.x - px, 0f), px - l.right)
                                val dy = max(max(l.top - py, 0f), py - l.bottom)
                                val d = hypot(dx, dy)
                                if (d < bestD) { bestD = d; best = l }
                            }
                            if (best != null && bestD < 8f) editing = best
                        }
                    }
            ) {
                drawImage(
                    image = image,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                )
                if (!isPreview) {
                    val kc = size.width / (shown.width / DISPLAY_SCALE)
                    for (l in lines) {
                        val edited = edits.containsKey("${l.page}:${l.index}")
                        val tl = Offset(l.x * kc, l.top * kc)
                        val sz = Size((l.right - l.x) * kc, (l.bottom - l.top) * kc)
                        if (edited) drawRect(Color(0x3300C853), topLeft = tl, size = sz)
                        drawRect(
                            if (edited) Color(0xFF00C853) else Color(0x881E88E5),
                            topLeft = tl, size = sz, style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }

            if (preview != null) {
                OutlinedButton(onClick = { preview = null }) { Text("Back to editing view") }
            } else {
                OutlinedButton(
                    enabled = !busy && edits.keys.any { it.startsWith("$pageIndex:") },
                    onClick = {
                        busy = true
                        status = "Building preview…"
                        val list = editsFor(pageIndex)
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching { PdfTextEditor.preview(context, uri, list, pageIndex) }
                            }
                            r.onSuccess { preview = it; status = "Preview of this page with your edits." }
                                .onFailure { status = "Preview failed: ${it.message}" }
                            busy = false
                        }
                    }
                ) { Text("Preview this page") }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = flatten, onCheckedChange = { flatten = it })
                Text("Remove old text for good (flatten edited pages to images)")
            }

            Button(
                enabled = !busy && edits.isNotEmpty(),
                onClick = {
                    busy = true
                    status = "Saving…"
                    val list = editsFor(null)
                    val flat = flatten
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = PdfTextEditor.apply(context, uri, list, flat)
                                val name = "edited_${FileUtils.timestamp()}.pdf"
                                val saved = FileUtils.saveToDownloads(context, name, "application/pdf") { it.write(bytes) }
                                if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            }.getOrElse { "Edit failed: ${it.message}" }
                        }
                        status = msg
                        busy = false
                    }
                }
            ) { Text("Save edited PDF (${edits.size} change${if (edits.size == 1) "" else "s"})") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText(
            "Editing is per line. The new text keeps the line's position, size and colour. " +
                "Without 'flatten', the old text is only covered and may still exist inside the file."
        )
    }

    val ed = editing
    if (ed != null) {
        val key = "${ed.page}:${ed.index}"
        var draft by remember(ed) { mutableStateOf(edits[key] ?: ed.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit line") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Original: ${ed.text}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Leave empty to remove the line.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (draft == ed.text) edits.remove(key) else edits[key] = draft
                    preview = null
                    editing = null
                }) { Text("Apply") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { edits.remove(key); preview = null; editing = null }) { Text("Revert") }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            }
        )
    }
}
