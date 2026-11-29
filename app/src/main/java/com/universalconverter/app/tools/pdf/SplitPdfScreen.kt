package com.universalconverter.app.tools.pdf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SplitPdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var pageCount by remember { mutableIntStateOf(0) }
    var rangeText by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf(PdfQuality.STANDARD) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val count = withContext(Dispatchers.IO) {
                    runCatching { PdfEngine.pageCount(context, uri) }.getOrNull()
                }
                if (count == null) {
                    status = "Could not read this PDF."
                } else {
                    pdfUri = uri
                    pdfName = FileUtils.displayName(context, uri)
                    pageCount = count
                    status = ""
                }
            }
        }
    }

    ToolScaffold(title = "Split PDF", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }

        val uri = pdfUri
        if (uri != null) {
            Text("$pdfName — $pageCount pages")
            OutlinedTextField(
                value = rangeText,
                onValueChange = { v -> rangeText = v.filter { it.isDigit() || it == ',' || it == '-' || it == ' ' } },
                label = { Text("Pages, e.g. 1-3,5,8-10") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Fallback quality (only used if the file can't be split losslessly)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfQuality.entries.forEach { q ->
                    FilterChip(selected = q == quality, onClick = { quality = q }, label = { Text(q.label) })
                }
            }
            Button(
                enabled = !busy,
                onClick = {
                    val parsed = PdfEngine.parsePageRanges(rangeText, pageCount)
                    val pages = parsed.getOrNull()
                    if (pages == null) {
                        status = parsed.exceptionOrNull()?.message ?: "Invalid page range."
                        return@Button
                    }
                    busy = true
                    status = ""
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val saved = FileUtils.saveToDownloads(
                                    context, "split_${FileUtils.timestamp()}.pdf", "application/pdf"
                                ) { out -> PdfEngine.split(context, uri, pages, quality, out) }
                                saved != null
                            }.getOrDefault(false)
                        }
                        status = if (ok) "Extracted ${pages.size} page(s) to Downloads/UniversalConverter."
                        else "Split failed."
                        busy = false
                    }
                }
            ) { Text("Extract & Save") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Text and links are preserved. Encrypted/unsupported files fall back to an image-based split.")
    }
}
