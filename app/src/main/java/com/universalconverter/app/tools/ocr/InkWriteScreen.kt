package com.universalconverter.app.tools.ocr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.doc.TextPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private class InkPoint(val x: Float, val y: Float, val t: Long)

private val inkLanguages = listOf("Bangla" to "bn", "English" to "en", "Hindi" to "hi")

private suspend fun <T> Task<T>.awaitResult(): T? = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}

/**
 * Write with your finger on the screen and get typed text. Uses Google ML Kit Digital Ink
 * Recognition (free). The small language model is downloaded once, then it works offline.
 */
@Composable
fun InkWriteScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val strokes = remember { mutableStateListOf<List<InkPoint>>() }
    var current by remember { mutableStateOf<List<InkPoint>>(emptyList()) }
    var langIndex by remember { mutableIntStateOf(0) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    ToolScaffold(title = "Write → Typed Text (Ink)", mode = ToolMode.ONLINE, onBack = onBack) {
        Text("Language")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            inkLanguages.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == langIndex, onClick = { langIndex = i; candidates = emptyList() }, label = { Text(label) })
            }
        }

        Text("Write one word or one line below", style = MaterialTheme.typography.bodyMedium)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .background(Color.White)
                .border(1.dp, Color.Gray)
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        val t = System.currentTimeMillis()
                        strokes.add(listOf(InkPoint(p.x, p.y, t), InkPoint(p.x, p.y, t + 1)))
                        candidates = emptyList()
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { p ->
                            current = listOf(InkPoint(p.x, p.y, System.currentTimeMillis()))
                            candidates = emptyList()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            current = current + InkPoint(change.position.x, change.position.y, System.currentTimeMillis())
                        },
                        onDragEnd = {
                            if (current.isNotEmpty()) strokes.add(current)
                            current = emptyList()
                        },
                        onDragCancel = { current = emptyList() }
                    )
                }
        ) {
            val all = strokes.toList() + listOf(current)
            for (s in all) {
                if (s.size < 2) continue
                val path = Path().apply {
                    moveTo(s[0].x, s[0].y)
                    for (i in 1 until s.size) lineTo(s[i].x, s[i].y)
                }
                drawPath(
                    path, Color.Black,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = strokes.isNotEmpty() && !busy, onClick = { strokes.removeAt(strokes.lastIndex); candidates = emptyList() }) {
                Text("Undo")
            }
            OutlinedButton(enabled = strokes.isNotEmpty() && !busy, onClick = { strokes.clear(); candidates = emptyList() }) {
                Text("Clear")
            }
            Button(
                enabled = strokes.isNotEmpty() && !busy,
                onClick = {
                    busy = true
                    status = "Preparing…"
                    val tag = inkLanguages[langIndex].second
                    val snapshot = strokes.toList()
                    scope.launch {
                        val result = runCatching {
                            val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)
                                ?: error("This language is not supported")
                            val model = DigitalInkRecognitionModel.builder(id).build()
                            val manager = RemoteModelManager.getInstance()
                            val downloaded = manager.isModelDownloaded(model).awaitResult() ?: false
                            if (!downloaded) {
                                status = "Downloading the handwriting model (one time, needs internet)…"
                                manager.download(model, DownloadConditions.Builder().build()).awaitResult()
                            }
                            status = "Recognising…"
                            val inkBuilder = Ink.builder()
                            snapshot.forEach { s ->
                                val sb = Ink.Stroke.builder()
                                s.forEach { sb.addPoint(Ink.Point.create(it.x, it.y, it.t)) }
                                inkBuilder.addStroke(sb.build())
                            }
                            val recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
                            try {
                                recognizer.recognize(inkBuilder.build()).awaitResult()
                                    ?.candidates?.map { it.text }.orEmpty()
                            } finally {
                                recognizer.close()
                            }
                        }
                        result.onSuccess {
                            candidates = it
                            status = if (it.isEmpty()) "Could not read that. Try writing larger and clearer."
                            else "Tap the correct version to add it."
                        }.onFailure { status = "Recognition failed: ${it.message}" }
                        busy = false
                    }
                }
            ) { Text("Convert") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (candidates.isNotEmpty()) {
            Text("Suggestions")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                candidates.take(4).forEach { c ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            text = if (text.isEmpty()) c else "$text $c"
                            strokes.clear()
                            candidates = emptyList()
                        },
                        label = { Text(c) }
                    )
                }
            }
        }

        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Typed text (editable)") },
            minLines = 5,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = text.isNotBlank(), onClick = {
                clipboard.setText(AnnotatedString(text))
                status = "Copied to clipboard."
            }) { Text("Copy text") }
            Button(
                enabled = text.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val saved = FileUtils.saveToDownloads(
                                    context, "typed_${FileUtils.timestamp()}.pdf", "application/pdf"
                                ) { out -> TextPdfWriter.write(text, out, 14f) }
                                saved != null
                            }.getOrDefault(false)
                        }
                        status = if (ok) "Typed PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                        busy = false
                    }
                }
            ) { Text("Create typed PDF") }
        }

        StatusText(status)
        NoteText("Free Google ML Kit model, downloaded once; after that it works offline. Write one word or short line at a time for best accuracy.")
    }
}
