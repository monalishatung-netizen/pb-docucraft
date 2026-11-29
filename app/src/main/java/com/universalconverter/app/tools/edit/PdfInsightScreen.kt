package com.universalconverter.app.tools.edit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.doc.TextPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class InsightMode(val label: String) { SUMMARY("Key points summary"), MARKDOWN("PDF → Markdown") }

@Composable
fun PdfInsightScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(InsightMode.SUMMARY) }
    var count by remember { mutableIntStateOf(8) }
    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf<PdfTextExtractor.Loaded?>(null) }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun produce() {
        val ld = loaded ?: return
        val m = mode
        val n = count
        scope.launch {
            busy = true
            output = withContext(Dispatchers.Default) {
                if (m == InsightMode.SUMMARY) PdfInsight.summarize(PdfInsight.plainText(ld), n) else PdfInsight.toMarkdown(ld)
            }
            status = if (output.isBlank()) "Nothing to show." else "Done. You can edit the text below."
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Reading the PDF…"
                val r = withContext(Dispatchers.IO) { runCatching { PdfTextExtractor.load(context, uri) } }
                r.onSuccess {
                    pdfUri = uri
                    pdfName = FileUtils.displayName(context, uri)
                    loaded = it
                    output = ""
                    status = if (it.lines.isEmpty()) "No selectable text. For a scanned PDF run 'OCR PDF' first." else "Ready."
                }.onFailure { status = "Could not read the PDF: ${it.message}" }
                busy = false
            }
        }
    }

    ToolScaffold(title = "PDF Summary & Markdown", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }
        val ld = loaded
        if (ld != null && ld.lines.isNotEmpty()) {
            Text("$pdfName — ${ld.pageCount} page(s)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InsightMode.entries.forEach { m ->
                    FilterChip(selected = m == mode, onClick = { mode = m; output = "" }, label = { Text(m.label) })
                }
            }
            if (mode == InsightMode.SUMMARY) {
                Text("How many key sentences")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 8, 12, 20).forEach { n -> FilterChip(selected = count == n, onClick = { count = n }, label = { Text("$n") }) }
                }
            }
            Button(enabled = !busy, onClick = { produce() }) {
                Text(if (mode == InsightMode.SUMMARY) "Summarise" else "Convert to Markdown")
            }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (output.isNotBlank()) {
            OutlinedTextField(value = output, onValueChange = { output = it }, label = { Text("Result (editable)") }, minLines = 8, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(output)); status = "Copied." }) { Text("Copy") }
                Button(onClick = {
                    scope.launch {
                        val isMd = mode == InsightMode.MARKDOWN
                        val saved = withContext(Dispatchers.IO) {
                            FileUtils.saveToDownloads(
                                context, "pdf_${FileUtils.timestamp()}.${if (isMd) "md" else "txt"}",
                                if (isMd) "text/markdown" else "text/plain"
                            ) { it.write(output.toByteArray(Charsets.UTF_8)) }
                        }
                        status = if (saved != null) "Saved to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                    }
                }) { Text(if (mode == InsightMode.MARKDOWN) "Save .md" else "Save .txt") }
                OutlinedButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                FileUtils.saveToDownloads(context, "summary_${FileUtils.timestamp()}.pdf", "application/pdf") { out ->
                                    TextPdfWriter.write(output, out, 12f)
                                } != null
                            }.getOrDefault(false)
                        }
                        status = if (ok) "PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                    }
                }) { Text("Save PDF") }
            }
        }
        StatusText(status)
        NoteText("The summary picks the most important existing sentences (it does not write new ones and is not a generative AI). It works offline in any language.")
    }
}
