package com.universalconverter.app.tools.table

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.ocr.OcrConfig
import com.universalconverter.app.tools.ocr.OcrEnginePicker
import com.universalconverter.app.tools.ocr.OcrRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TableExcelScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cfg by remember { mutableStateOf(OcrConfig()) }
    var tsv by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2400) }
                if (bmp == null) status = "Could not load this image." else { bitmap = bmp; tsv = ""; status = "" }
            }
        }
    }

    val bmp = bitmap

    ToolScaffold(title = "Table Photo → Excel", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if (bmp == null) "Choose a photo of a table" else "Change photo") }

        if (bmp != null) {
            Image(bitmap = bmp.asImageBitmap(), contentDescription = "Table", modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp))
            OcrEnginePicker(cfg = cfg, onChange = { cfg = it })
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Reading the table…"
                    val config = cfg
                    scope.launch {
                        val r = runCatching {
                            val items = OcrRunner.lines(context, bmp, config, words = true, onStatus = { status = it })
                            TableBuilder.build(items)
                        }
                        r.onSuccess { grid ->
                            tsv = TableBuilder.toTsv(grid)
                            status = if (grid.isEmpty()) "No text found." else
                                "${grid.size} rows × ${grid.maxOf { it.size }} columns. Fix any cell below (columns are separated by a Tab)."
                        }.onFailure { status = it.message ?: "Recognition failed." }
                        busy = false
                    }
                }
            ) { Text("Read table") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (tsv.isNotBlank()) {
            OutlinedTextField(
                value = tsv, onValueChange = { tsv = it },
                label = { Text("Table (editable, one row per line, Tab between columns)") },
                minLines = 8, textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            val grid = TableBuilder.fromTsv(tsv)
                            val saved = withContext(Dispatchers.IO) {
                                FileUtils.saveToDownloads(
                                    context, "table_${FileUtils.timestamp()}.xlsx",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                ) { XlsxWriter.write(grid, it) }
                            }
                            status = if (saved != null) "Excel file saved to Downloads/UniversalConverter."
                            else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        }
                    }
                ) { Text("Save .xlsx") }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            val grid = TableBuilder.fromTsv(tsv)
                            val saved = withContext(Dispatchers.IO) {
                                FileUtils.saveToDownloads(context, "table_${FileUtils.timestamp()}.csv", "text/csv") {
                                    it.write(("\uFEFF" + XlsxWriter.toCsv(grid)).toByteArray(Charsets.UTF_8))
                                }
                            }
                            status = if (saved != null) "CSV saved to Downloads/UniversalConverter."
                            else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        }
                    }
                ) { Text("Save .csv") }
            }
        }
        StatusText(status)
        NoteText("Works best on straight, well-lit photos with clear columns. Always check the numbers before you use them.")
    }
}
