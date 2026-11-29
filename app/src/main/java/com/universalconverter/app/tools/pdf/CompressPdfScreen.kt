package com.universalconverter.app.tools.pdf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.ui.UnitSelector
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val levelNames = listOf("Light", "Medium", "Strong")
private val levelStart = listOf(0, 2, 4)

@Composable
fun CompressPdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var originalSize by remember { mutableLongStateOf(-1L) }
    var level by remember { mutableIntStateOf(1) }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var fitA4 by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { PdfEngine.pageCount(context, uri) }.isSuccess }
                if (!ok) {
                    status = "Could not read this PDF."
                } else {
                    pdfUri = uri
                    pdfName = FileUtils.displayName(context, uri)
                    originalSize = FileUtils.fileSize(context, uri)
                    status = ""
                }
            }
        }
    }

    ToolScaffold(title = "Compress / Resize PDF", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }

        val uri = pdfUri
        if (uri != null) {
            Text("$pdfName — ${if (originalSize >= 0) FileUtils.formatSize(originalSize) else "size unknown"}")

            Text("Compression")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                levelNames.forEachIndexed { i, n ->
                    FilterChip(selected = i == level, onClick = { level = i }, label = { Text(n) })
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { v -> targetText = v.filter { it.isDigit() || it == '.' } },
                    label = { Text("Target size (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                UnitSelector(useMb = useMb, onChange = { useMb = it })
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = fitA4, onCheckedChange = { fitA4 = it })
                Text("Resize every page to A4")
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Compressing… this can take a while for big files."
                    val targetBytes = targetText.toDoubleOrNull()
                        ?.let { (it * if (useMb) 1024.0 * 1024.0 else 1024.0).toLong() }
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            runCatching {
                                val r = PdfEngine.compress(context, uri, levelStart[level], targetBytes, fitA4)
                                if (originalSize in 1..r.bytes.size.toLong() && !fitA4) {
                                    "The result (${FileUtils.formatSize(r.bytes.size.toLong())}) is not smaller than the " +
                                        "original, so nothing was saved. The PDF is probably already compact."
                                } else {
                                    val name = "compressed_${FileUtils.timestamp()}.pdf"
                                    val saved = FileUtils.saveToDownloads(context, name, "application/pdf") { it.write(r.bytes) }
                                    if (saved == null) "Save failed: ${FileUtils.lastError ?: "unknown error"}" else {
                                        val note = if (!r.reachedTarget) " (Target not reachable; this is the smallest possible.)" else ""
                                        "Saved $name — ${FileUtils.formatSize(r.bytes.size.toLong())}" +
                                            (if (originalSize > 0) " (was ${FileUtils.formatSize(originalSize)})" else "") + note
                                    }
                                }
                            }.getOrElse { "Compression failed: ${it.message}" }
                        }
                        status = outcome
                        busy = false
                    }
                }
            ) { Text("Compress & Save") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Pages are re-rendered as compressed images, so text becomes non-selectable in the output. Keep the original if you need text.")
    }
}
