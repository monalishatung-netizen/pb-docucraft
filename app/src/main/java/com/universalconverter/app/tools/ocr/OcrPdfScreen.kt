package com.universalconverter.app.tools.ocr

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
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
import com.universalconverter.app.tools.pdf.JpegPdfWriter
import com.universalconverter.app.tools.pdf.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
fun OcrPdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var pageCount by remember { mutableIntStateOf(0) }
    var cfg by remember { mutableStateOf(OcrConfig()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val n = withContext(Dispatchers.IO) { runCatching { PdfEngine.pageCount(context, uri) }.getOrNull() }
                if (n == null) status = "Could not read this PDF." else {
                    pdfUri = uri
                    pdfName = FileUtils.displayName(context, uri)
                    pageCount = n
                    status = ""
                }
            }
        }
    }

    ToolScaffold(title = "OCR PDF (make scans searchable)", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text(if (pdfUri == null) "Choose scanned PDF" else "Change PDF")
        }
        val uri = pdfUri
        if (uri != null) {
            Text("$pdfName — $pageCount page(s)")
            OcrEnginePicker(cfg = cfg, onChange = { cfg = it })
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    val config = cfg
                    scope.launch {
                        val r = runCatching {
                            val k = 2.5f
                            val bos = ByteArrayOutputStream()
                            JpegPdfWriter(context, 0.85f).use { writer ->
                                for (i in 0 until pageCount) {
                                    status = "Page ${i + 1} / $pageCount: reading the text…"
                                    val bmp = withContext(Dispatchers.IO) { PdfEngine.renderPageBitmap(context, uri, i, k) }
                                    val lines = OcrRunner.lines(context, bmp, config, words = false, onStatus = { status = it })
                                    withContext(Dispatchers.IO) { writer.addPageWithText(bmp, bmp.width / k, bmp.height / k, lines) }
                                    bmp.recycle()
                                }
                                writer.save(bos)
                            }
                            bos.toByteArray()
                        }
                        r.onSuccess { bytes ->
                            val name = "searchable_${FileUtils.timestamp()}.pdf"
                            val saved = withContext(Dispatchers.IO) {
                                FileUtils.saveToDownloads(context, name, "application/pdf") { it.write(bytes) }
                            }
                            status = if (saved != null) "Saved $name to Downloads/UniversalConverter."
                            else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        }.onFailure { status = it.message ?: "OCR failed." }
                        busy = false
                    }
                }
            ) { Text("Make searchable PDF") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("The pages look exactly like the scan; the recognised text is added invisibly so you can search and copy it. Bangla and Hindi text needs the phone's Noto fonts; lines that cannot be added are skipped.")
    }
}
