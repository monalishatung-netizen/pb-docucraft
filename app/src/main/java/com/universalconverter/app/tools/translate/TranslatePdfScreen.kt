package com.universalconverter.app.tools.translate

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.awaitResult
import com.universalconverter.app.tools.edit.LineEdit
import com.universalconverter.app.tools.edit.PdfTextEditor
import com.universalconverter.app.tools.edit.PdfTextExtractor
import com.universalconverter.app.tools.ocr.LayoutTyper
import com.universalconverter.app.tools.ocr.OcrConfig
import com.universalconverter.app.tools.ocr.OcrEnginePicker
import com.universalconverter.app.tools.ocr.OcrEngineType
import com.universalconverter.app.tools.ocr.OcrRunner
import com.universalconverter.app.tools.pdf.JpegPdfWriter
import com.universalconverter.app.tools.pdf.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val pdfLangs = listOf(
    "Bangla" to TranslateLanguage.BENGALI,
    "English" to TranslateLanguage.ENGLISH,
    "Hindi" to TranslateLanguage.HINDI
)

private fun defaultOcr(srcIdx: Int): OcrConfig = when (srcIdx) {
    1 -> OcrConfig(OcrEngineType.MLKIT)
    0 -> OcrConfig(OcrEngineType.TESSERACT, langIndex = 1)
    else -> OcrConfig(OcrEngineType.TESSERACT, langIndex = 2)
}

/**
 * Translates a whole PDF and keeps the layout:
 *  - PDFs with real text: every line is translated and rewritten in place (same position, size, colour).
 *  - Scanned PDFs: each page is read with OCR, translated, and the translated text is typed over the page.
 */
object PdfTranslator {

    suspend fun run(
        context: android.content.Context,
        uri: Uri,
        translator: Translator,
        loaded: PdfTextExtractor.Loaded,
        ocr: OcrConfig,
        flattenOld: Boolean,
        onStatus: (String) -> Unit
    ): ByteArray {
        onStatus("Downloading the language model if needed (one time, needs internet)…")
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitResult()

        return if (loaded.lines.isNotEmpty()) {
            val edits = ArrayList<LineEdit>()
            val total = loaded.lines.values.sumOf { it.size }
            var done = 0
            for ((page, lines) in loaded.lines) {
                for (ln in lines) {
                    done++
                    if (done % 5 == 0) onStatus("Translating… $done / $total lines")
                    if (ln.text.none { it.isLetter() }) continue
                    val t = translator.translate(ln.text).awaitResult().orEmpty()
                    if (t.isNotBlank()) edits.add(LineEdit(page, ln.index, t))
                }
            }
            onStatus("Writing the translated PDF…")
            withContext(Dispatchers.IO) { PdfTextEditor.apply(context, uri, edits, flattenOld) }
        } else {
            val bos = ByteArrayOutputStream()
            val k = 2.5f
            val pages = loaded.pageCount
            JpegPdfWriter(context, 0.88f).use { writer ->
                for (i in 0 until pages) {
                    onStatus("Page ${i + 1} / $pages: reading the text…")
                    val bmp = withContext(Dispatchers.IO) { PdfEngine.renderPageBitmap(context, uri, i, k) }
                    val items = OcrRunner.lines(context, bmp, ocr, words = false, onStatus = onStatus)
                    onStatus("Page ${i + 1} / $pages: translating…")
                    val texts = items.map { ln ->
                        if (ln.text.none { it.isLetter() }) ln.text
                        else translator.translate(ln.text).awaitResult().orEmpty().ifBlank { ln.text }
                    }
                    val typed = withContext(Dispatchers.Default) { LayoutTyper.render(bmp, items, texts, serif = false) }
                    withContext(Dispatchers.IO) { writer.addPage(typed, bmp.width / k, bmp.height / k) }
                    bmp.recycle()
                    typed.recycle()
                }
                writer.save(bos)
            }
            bos.toByteArray()
        }
    }
}

@Composable
fun TranslatePdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var srcIdx by remember { mutableIntStateOf(1) }
    var dstIdx by remember { mutableIntStateOf(0) }
    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfName by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf<PdfTextExtractor.Loaded?>(null) }
    var ocr by remember { mutableStateOf(defaultOcr(1)) }
    var flatten by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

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
                    status = if (it.lines.isEmpty()) "No selectable text: this is a scanned PDF, so it will be read with OCR."
                    else "${it.pageCount} page(s), text found. The layout will be kept."
                }.onFailure { status = "Could not read the PDF: ${it.message}" }
                busy = false
            }
        }
    }

    val ld = loaded
    ToolScaffold(title = "Translate PDF (keeps layout)", mode = ToolMode.ONLINE, onBack = onBack) {
        Text("From")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pdfLangs.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == srcIdx, onClick = { srcIdx = i; if (dstIdx == i) dstIdx = (i + 1) % 3; ocr = defaultOcr(i) }, label = { Text(label) })
            }
        }
        Text("To")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pdfLangs.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == dstIdx, onClick = { dstIdx = i; if (srcIdx == i) { srcIdx = (i + 1) % 3; ocr = defaultOcr(srcIdx) } }, label = { Text(label) })
            }
        }

        Button(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text(if (pdfUri == null) "Choose PDF" else "Change PDF")
        }

        if (ld != null) {
            Text("$pdfName — ${ld.pageCount} page(s)")
            if (ld.lines.isEmpty()) {
                OcrEnginePicker(cfg = ocr, onChange = { ocr = it })
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = flatten, onCheckedChange = { flatten = it })
                    Text("Remove the original text for good (pages become images)")
                }
            }

            Button(
                enabled = !busy && srcIdx != dstIdx,
                onClick = {
                    val uri = pdfUri ?: return@Button
                    busy = true
                    val cfg = ocr
                    val fl = flatten
                    scope.launch {
                        val translator = Translation.getClient(
                            TranslatorOptions.Builder()
                                .setSourceLanguage(pdfLangs[srcIdx].second)
                                .setTargetLanguage(pdfLangs[dstIdx].second)
                                .build()
                        )
                        val r = runCatching { PdfTranslator.run(context, uri, translator, ld, cfg, fl) { status = it } }
                        translator.close()
                        r.onSuccess { bytes ->
                            val name = "translated_${FileUtils.timestamp()}.pdf"
                            val saved = withContext(Dispatchers.IO) {
                                FileUtils.saveToDownloads(context, name, "application/pdf") { it.write(bytes) }
                            }
                            status = if (saved != null) "Saved $name to Downloads/UniversalConverter."
                            else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                        }.onFailure { status = "Translation failed: ${it.message}" }
                        busy = false
                    }
                }
            ) { Text("Translate the PDF") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Each line is translated on its own, so long sentences split over several lines can read a little stiff. Translated text that is longer than the original is shrunk to fit. Please read the result before you use it.")
    }
}
