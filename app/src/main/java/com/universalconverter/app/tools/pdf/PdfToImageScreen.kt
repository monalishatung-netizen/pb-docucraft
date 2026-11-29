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
import com.universalconverter.app.core.ui.FormatSelector
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.OutFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val dpiOptions = listOf(
    "Screen (72 dpi)" to 1f,
    "Standard (150 dpi)" to 150f / 72f,
    "Print (300 dpi)" to 300f / 72f
)

@Composable
fun PdfToImageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var pageCount by remember { mutableIntStateOf(0) }
    var rangeText by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var dpiIndex by remember { mutableIntStateOf(1) }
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

    ToolScaffold(title = "PDF to Image", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }

        val uri = pdfUri
        if (uri != null) {
            Text("$pdfName — $pageCount pages")
            OutlinedTextField(
                value = rangeText,
                onValueChange = { v -> rangeText = v.filter { it.isDigit() || it == ',' || it == '-' || it == ' ' } },
                label = { Text("Pages (blank = all), e.g. 1-3,5") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Format")
            FormatSelector(
                selected = format,
                onSelect = { format = it },
                options = listOf(OutFormat.JPG, OutFormat.PNG)
            )
            Text("Resolution")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dpiOptions.forEachIndexed { i, (label, _) ->
                    FilterChip(selected = i == dpiIndex, onClick = { dpiIndex = i }, label = { Text(label) })
                }
            }
            Button(
                enabled = !busy,
                onClick = {
                    val pages: List<Int>
                    if (rangeText.isBlank()) {
                        pages = (0 until pageCount).toList()
                    } else {
                        val parsed = PdfEngine.parsePageRanges(rangeText, pageCount)
                        val p = parsed.getOrNull()
                        if (p == null) {
                            status = parsed.exceptionOrNull()?.message ?: "Invalid page range."
                            return@Button
                        }
                        pages = p
                    }
                    busy = true
                    val scale = dpiOptions[dpiIndex].second
                    val base = pdfName.substringBeforeLast('.').ifBlank { "pdf" }
                    scope.launch {
                        var saved = 0
                        for ((n, index) in pages.withIndex()) {
                            status = "Saving ${n + 1} / ${pages.size}…"
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bmp = PdfEngine.renderPageBitmap(context, uri, index, scale)
                                    val name = "${base}_page${index + 1}_${FileUtils.timestamp()}.${format.ext}"
                                    val result = FileUtils.saveToDownloads(context, name, format.mime) { out ->
                                        bmp.compress(format.compressFormat(), 92, out)
                                    }
                                    bmp.recycle()
                                    result != null
                                }.getOrDefault(false)
                            }
                            if (ok) saved++
                        }
                        status = "Saved $saved of ${pages.size} image(s) to Downloads/UniversalConverter."
                        busy = false
                    }
                }
            ) { Text("Convert & Save") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Higher resolution gives sharper images but larger files and uses more memory on big pages.")
    }
}
