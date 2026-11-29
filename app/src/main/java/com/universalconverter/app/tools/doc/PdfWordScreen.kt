package com.universalconverter.app.tools.doc

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class WordMode(val label: String) {
    SAME_LOOK("Editable – same look (recommended)"),
    FLOWING("Editable – flowing text"),
    EXACT("Exact look (not editable)")
}

private const val NO_TEXT_MESSAGE =
    "No selectable text found. This looks like a scanned PDF — use 'Exact look' mode, " +
        "or run OCR first with 'Handwritten → Typed PDF'."

@Composable
fun PdfWordScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(WordMode.SAME_LOOK) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val chosen = mode
            scope.launch {
                busy = true
                status = "Converting…"
                val message = withContext(Dispatchers.IO) {
                    runCatching {
                        val base = FileUtils.displayName(context, uri).substringBeforeLast('.').ifBlank { "document" }
                        val name = "${base}_${FileUtils.timestamp()}.docx"
                        when (chosen) {
                            WordMode.SAME_LOOK -> {
                                val pages = DocxTools.extractPageLines(context, uri)
                                if (pages.all { it.lines.isEmpty() }) {
                                    return@runCatching NO_TEXT_MESSAGE
                                }
                                val saved = FileUtils.saveToDownloads(context, name, DocxTools.DOCX_MIME) { out ->
                                    DocxTools.writeSameLookDocx(context, uri, pages, out)
                                }
                                if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            }
                            WordMode.FLOWING -> {
                                val pages = DocxTools.extractPageLines(context, uri)
                                if (pages.all { it.lines.isEmpty() }) {
                                    return@runCatching NO_TEXT_MESSAGE
                                }
                                val saved = FileUtils.saveToDownloads(context, name, DocxTools.DOCX_MIME) { out ->
                                    DocxTools.writeFlowingDocx(pages, out)
                                }
                                if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            }
                            WordMode.EXACT -> {
                                val saved = FileUtils.saveToDownloads(context, name, DocxTools.DOCX_MIME) { out ->
                                    DocxTools.writeExactDocx(context, uri, out)
                                }
                                if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            }
                        }
                    }.getOrElse { if (it.message == "NO_TEXT") NO_TEXT_MESSAGE else "Conversion failed: ${it.message}" }
                }
                status = message
                busy = false
            }
        }
    }

    val docxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Converting…"
                val message = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = DocxTools.readDocxText(context, uri)
                        if (text.isBlank()) return@runCatching "No text found in this document."
                        val base = FileUtils.displayName(context, uri).substringBeforeLast('.').ifBlank { "document" }
                        val name = "${base}_${FileUtils.timestamp()}.pdf"
                        val saved = FileUtils.saveToDownloads(context, name, "application/pdf") { out ->
                            TextPdfWriter.write(text, out, 12f)
                        }
                        if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                    }.getOrElse { "Conversion failed: ${it.message}" }
                }
                status = message
                busy = false
            }
        }
    }

    ToolScaffold(title = "PDF ↔ Word (Free Pipeline)", mode = ToolMode.ONLINE, onBack = onBack) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Free mode — please note", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Same look: the page design (tables, lines, logos, photos, colours) stays as a background and " +
                        "every text line becomes real, editable Word text at the original spot. " +
                        "Flowing text: rebuilds normal paragraphs, but tables/columns/images are not rebuilt. " +
                        "Exact look: identical pages, not editable. Word may place text a point or two differently.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Text("PDF → Word (.docx)", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WordMode.entries.forEach { m ->
                FilterChip(selected = m == mode, onClick = { mode = m }, label = { Text(m.label) })
            }
        }
        Button(enabled = !busy, onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) {
            Text("Choose PDF and convert")
        }

        Text("Word (.docx) → PDF", style = MaterialTheme.typography.titleMedium)
        Button(enabled = !busy, onClick = { docxPicker.launch(arrayOf(DocxTools.DOCX_MIME)) }) {
            Text("Choose .docx and convert")
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Tip: to change text inside a PDF itself, use 'Edit PDF Text' — it keeps the original look.")
    }
}
