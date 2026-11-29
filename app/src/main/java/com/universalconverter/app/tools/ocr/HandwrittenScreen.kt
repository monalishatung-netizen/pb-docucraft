package com.universalconverter.app.tools.ocr

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.doc.TextPdfWriter
import com.universalconverter.app.tools.pdf.JpegPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val fontSizes = listOf(11f, 12f, 14f, 16f)

private enum class OutMode(val label: String) {
    SAME_LAYOUT("Same layout (typed over the page)"),
    PLAIN("Plain typed text PDF")
}

@Composable
fun HandwrittenScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cfg by remember { mutableStateOf(OcrConfig(OcrEngineType.TESSERACT)) }
    var outMode by remember { mutableStateOf(OutMode.SAME_LAYOUT) }
    var lines by remember { mutableStateOf<List<OcrLine>>(emptyList()) }
    val texts = remember { mutableStateListOf<String>() }
    var plainText by remember { mutableStateOf("") }
    var serif by remember { mutableStateOf(false) }
    var typedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var fontIndex by remember { mutableIntStateOf(1) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2400) }
                if (bmp == null) status = "Could not load this image." else {
                    bitmap = bmp
                    lines = emptyList()
                    texts.clear()
                    plainText = ""
                    typedPreview = null
                    status = ""
                }
            }
        }
    }

    val bmp = bitmap

    ToolScaffold(title = "Handwritten → Typed PDF", mode = ToolMode.ONLINE, onBack = onBack) {
        Text("Step 1 — choose a photo or scan of the handwriting")
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) {
            Text(if (bmp == null) "Choose image" else "Change image")
        }
        if (bmp != null) {
            Image(
                bitmap = (typedPreview ?: bmp).asImageBitmap(),
                contentDescription = "Selected image",
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
            )

            Text("Step 2 — choose the recognition engine")
            OcrEnginePicker(cfg = cfg, onChange = { cfg = it })

            Text("Output")
            OutMode.entries.forEach { m ->
                FilterChip(selected = m == outMode, onClick = { outMode = m }, label = { Text(m.label) })
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Recognising…"
                    typedPreview = null
                    val config = cfg
                    scope.launch {
                        val result: Result<List<OcrLine>> = runCatching {
                            OcrRunner.lines(context, bmp, config, words = false, onStatus = { status = it })
                        }
                        result.onSuccess { found ->
                            lines = found
                            texts.clear()
                            texts.addAll(found.map { it.text })
                            plainText = found.joinToString("\n") { it.text }
                            status = if (found.isEmpty())
                                "No text recognised. Try a clearer, well-lit photo or the other engine."
                            else "Found ${found.size} line(s). Please review and correct the text below."
                        }.onFailure { status = it.message ?: "Recognition failed." }
                        busy = false
                    }
                }
            ) { Text("Step 3 — Recognise") }
            NoteText("Tesseract and PaddleOCR download their free models on first use (internet needed once). ML Kit works fully offline.")
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (bmp != null && lines.isNotEmpty()) {
            Text("Step 4 — correct the text")
            if (outMode == OutMode.SAME_LAYOUT) {
                lines.forEachIndexed { i, _ ->
                    OutlinedTextField(
                        value = texts.getOrElse(i) { "" },
                        onValueChange = { texts[i] = it; typedPreview = null },
                        label = { Text("Line ${i + 1}") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text("Typeface")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !serif, onClick = { serif = false; typedPreview = null }, label = { Text("Sans") })
                    FilterChip(selected = serif, onClick = { serif = true; typedPreview = null }, label = { Text("Serif") })
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        val snapshot = texts.toList()
                        scope.launch {
                            typedPreview = withContext(Dispatchers.Default) {
                                LayoutTyper.render(bmp, lines, snapshot, serif)
                            }
                            status = "Preview of the typed page."
                            busy = false
                        }
                    }
                ) { Text("Preview typed page") }

                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        val snapshot = texts.toList()
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val page = typedPreview ?: LayoutTyper.render(bmp, lines, snapshot, serif)
                                    val portrait = page.width <= page.height
                                    val saved = FileUtils.saveToDownloads(
                                        context, "typed_layout_${FileUtils.timestamp()}.pdf", "application/pdf"
                                    ) { out ->
                                        JpegPdfWriter(context, 0.92f).use { w ->
                                            if (portrait) w.addPage(page, 595f, 842f) else w.addPage(page, 842f, 595f)
                                            w.save(out)
                                        }
                                    }
                                    saved != null
                                }.getOrDefault(false)
                            }
                            status = if (ok) "Same-layout PDF saved to Downloads/UniversalConverter."
                            else "Could not create the PDF."
                            busy = false
                        }
                    }
                ) { Text("Step 5 — Create same-layout PDF") }
            } else {
                OutlinedTextField(
                    value = plainText,
                    onValueChange = { plainText = it },
                    label = { Text("Recognised text (editable)") },
                    minLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fontSizes.forEachIndexed { i, s ->
                        FilterChip(selected = i == fontIndex, onClick = { fontIndex = i }, label = { Text("${s.toInt()} pt") })
                    }
                }
                Button(
                    enabled = !busy && plainText.isNotBlank(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val saved = FileUtils.saveToDownloads(
                                        context, "typed_${FileUtils.timestamp()}.pdf", "application/pdf"
                                    ) { out -> TextPdfWriter.write(plainText, out, fontSizes[fontIndex]) }
                                    saved != null
                                }.getOrDefault(false)
                            }
                            status = if (ok) "Typed PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                            busy = false
                        }
                    }
                ) { Text("Step 5 — Create typed PDF") }
            }
        }

        StatusText(status)
        NoteText("Neat, well-lit handwriting works best. Cursive or messy writing will need corrections in step 4 — that step is what guarantees the final typed result is right.")
    }
}
