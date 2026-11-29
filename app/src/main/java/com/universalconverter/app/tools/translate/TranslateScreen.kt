package com.universalconverter.app.tools.translate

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
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.awaitResult
import com.universalconverter.app.tools.doc.TextPdfWriter
import com.universalconverter.app.tools.edit.PdfTextExtractor
import com.universalconverter.app.tools.ocr.OcrConfig
import com.universalconverter.app.tools.ocr.OcrEngineType
import com.universalconverter.app.tools.ocr.OcrRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val languages = listOf(
    "Bangla" to TranslateLanguage.BENGALI,
    "English" to TranslateLanguage.ENGLISH,
    "Hindi" to TranslateLanguage.HINDI
)

@Composable
fun TranslateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var srcIdx by remember { mutableIntStateOf(0) }
    var dstIdx by remember { mutableIntStateOf(1) }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Reading the PDF…"
                val r = withContext(Dispatchers.IO) { runCatching { PdfTextExtractor.load(context, uri) } }
                r.onSuccess { loaded ->
                    val text = (0 until loaded.pageCount).joinToString("\n\n") { p ->
                        loaded.lines[p].orEmpty().joinToString("\n") { it.text }
                    }.trim()
                    input = text
                    status = if (text.isBlank()) "No selectable text in this PDF (scanned?). Try 'photo' instead." else "Text loaded."
                }.onFailure { status = "Could not read the PDF: ${it.message}" }
                busy = false
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Reading the photo…"
                val cfg = if (srcIdx == 1) OcrConfig(OcrEngineType.MLKIT)
                else OcrConfig(OcrEngineType.TESSERACT, langIndex = if (srcIdx == 0) 1 else 2)
                val r = runCatching {
                    val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2400) }
                        ?: error("Could not load the image")
                    OcrRunner.lines(context, bmp, cfg, words = false, onStatus = { status = it })
                }
                r.onSuccess { lines ->
                    input = lines.joinToString("\n") { it.text }
                    status = if (lines.isEmpty()) "No text recognised." else "Text loaded. Please check it before translating."
                }.onFailure { status = it.message ?: "Recognition failed." }
                busy = false
            }
        }
    }

    ToolScaffold(title = "Translate (Bangla · English · Hindi)", mode = ToolMode.ONLINE, onBack = onBack) {
        Text("From")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languages.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == srcIdx, onClick = { srcIdx = i; if (dstIdx == i) dstIdx = (i + 1) % 3 }, label = { Text(label) })
            }
        }
        Text("To")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languages.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == dstIdx, onClick = { dstIdx = i; if (srcIdx == i) srcIdx = (i + 1) % 3 }, label = { Text(label) })
            }
        }

        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Text to translate") },
            minLines = 5,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) { Text("Load from PDF") }
            OutlinedButton(enabled = !busy, onClick = { photoPicker.launch("image/*") }) { Text("Load from photo") }
        }

        Button(
            enabled = !busy && input.isNotBlank() && srcIdx != dstIdx,
            onClick = {
                busy = true
                status = "Preparing the translator…"
                val src = languages[srcIdx].second
                val dst = languages[dstIdx].second
                val text = input
                scope.launch {
                    val r = runCatching {
                        val translator = Translation.getClient(
                            TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build()
                        )
                        try {
                            status = "Downloading the language model if needed (one time, needs internet)…"
                            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitResult()
                            status = "Translating…"
                            val out = StringBuilder()
                            for (line in text.split("\n")) {
                                if (line.isBlank()) out.append('\n') else out.append(translator.translate(line).awaitResult().orEmpty()).append('\n')
                            }
                            out.toString().trimEnd()
                        } finally {
                            translator.close()
                        }
                    }
                    r.onSuccess { output = it; status = "Done." }.onFailure { status = "Translation failed: ${it.message}" }
                    busy = false
                }
            }
        ) { Text("Translate") }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (output.isNotBlank()) {
            OutlinedTextField(
                value = output,
                onValueChange = { output = it },
                label = { Text("Translation (editable)") },
                minLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(output)); status = "Copied." }) { Text("Copy") }
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val saved = FileUtils.saveToDownloads(
                                        context, "translation_${FileUtils.timestamp()}.pdf", "application/pdf"
                                    ) { out -> TextPdfWriter.write(output, out, 12f) }
                                    saved != null
                                }.getOrDefault(false)
                            }
                            status = if (ok) "PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                            busy = false
                        }
                    }
                ) { Text("Save as PDF") }
            }
        }

        StatusText(status)
        NoteText("Free Google ML Kit translation. Each language model is downloaded once, then it works offline. Machine translation can make mistakes, so read it before you use it.")
    }
}
