package com.universalconverter.app.tools.idphoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.FormatSelector
import com.universalconverter.app.core.ui.LabeledSlider
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.ui.UnitSelector
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.ImageResizer
import com.universalconverter.app.core.util.OutFormat
import com.universalconverter.app.core.util.awaitResult
import com.universalconverter.app.tools.image.AiBackgroundRemover
import com.universalconverter.app.tools.pdf.JpegPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class Preset(val label: String, val wMm: Float, val hMm: Float)

private val presets = listOf(
    Preset("35 × 45 mm (passport / India)", 35f, 45f),
    Preset("51 × 51 mm (2 × 2 in)", 51f, 51f),
    Preset("25 × 35 mm (small ID)", 25f, 35f),
    Preset("Custom (px)", 0f, 0f)
)

private val bgChoices: List<Pair<String, Int>> = listOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Light blue" to 0xFFD6E6F7.toInt(),
    "Blue" to 0xFF3D7BD9.toInt(),
    "Red" to 0xFFC62828.toInt(),
    "Gray" to 0xFFE0E0E0.toInt()
)

private fun mmToPx(mm: Float): Int = (mm / 25.4f * 300f).roundToInt()

private fun composePhoto(base: Bitmap, face: Rect, outW: Int, outH: Int, fraction: Float, bg: Int): Bitmap {
    val ch = face.height() / fraction
    val cw = ch * outW / outH
    val left = face.exactCenterX() - cw / 2f
    val top = (face.exactCenterY() - 0.03f * ch) - ch / 2f
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(bg)
    val m = Matrix()
    val s = outH / ch
    m.postTranslate(-left, -top)
    m.postScale(s, s)
    canvas.drawBitmap(base, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
}

/** A4 sheet at 300 dpi with as many copies of the photo as requested (or as fit). */
private fun buildSheet(photo: Bitmap, copies: Int): Bitmap {
    val pageW = 2480
    val pageH = 3508
    val margin = 100
    val gap = 30
    val sheet = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    canvas.drawColor(Color.WHITE)
    val cols = max(1, (pageW - 2 * margin + gap) / (photo.width + gap))
    val rows = max(1, (pageH - 2 * margin + gap) / (photo.height + gap))
    val count = min(copies, cols * rows)
    val guide = Paint().apply { style = Paint.Style.STROKE; color = Color.LTGRAY; strokeWidth = 2f }
    for (i in 0 until count) {
        val x = margin + (i % cols) * (photo.width + gap)
        val y = margin + (i / cols) * (photo.height + gap)
        canvas.drawBitmap(photo, x.toFloat(), y.toFloat(), null)
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + photo.width).toFloat(), (y + photo.height).toFloat(), guide)
    }
    return sheet
}

@Composable
fun IdPhotoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var presetIdx by remember { mutableIntStateOf(0) }
    var customW by remember { mutableStateOf("413") }
    var customH by remember { mutableStateOf("531") }
    var fraction by remember { mutableFloatStateOf(0.62f) }
    var bgIdx by remember { mutableIntStateOf(0) }
    var useAi by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var copies by remember { mutableIntStateOf(8) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2000) }
                if (bmp == null) status = "Could not load this image." else {
                    source = bmp
                    result = null
                    status = ""
                }
            }
        }
    }

    val src = source

    ToolScaffold(title = "ID / Passport Photo Maker", mode = ToolMode.ONLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) {
            Text(if (src == null) "Choose a clear front-facing photo" else "Change photo")
        }

        if (src != null) {
            Text("Photo size")
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEachIndexed { i, p ->
                    FilterChip(selected = i == presetIdx, onClick = { presetIdx = i; result = null }, label = { Text(p.label) })
                }
            }
            if (presetIdx == presets.lastIndex) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customW, onValueChange = { customW = it.filter { c -> c.isDigit() }; result = null },
                        label = { Text("Width (px)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customH, onValueChange = { customH = it.filter { c -> c.isDigit() }; result = null },
                        label = { Text("Height (px)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                }
            }
            LabeledSlider(
                "Face size in the photo: ${(fraction * 100).roundToInt()}% of the height",
                fraction, 0.45f..0.80f, { fraction = it; result = null }
            )
            Text("Background colour")
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                bgChoices.forEachIndexed { i, (label, _) ->
                    FilterChip(selected = i == bgIdx, onClick = { bgIdx = i; result = null }, label = { Text(label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = useAi, onCheckedChange = { useAi = it; result = null })
                Text("Replace the background with AI (model downloads once)")
            }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Finding the face…"
                    val p = presets[presetIdx]
                    val outW = if (p.wMm > 0f) mmToPx(p.wMm) else customW.toIntOrNull()?.coerceIn(50, 3000) ?: 413
                    val outH = if (p.hMm > 0f) mmToPx(p.hMm) else customH.toIntOrNull()?.coerceIn(50, 3000) ?: 531
                    val bg = bgChoices[bgIdx].second
                    val aiOn = useAi
                    val frac = fraction
                    scope.launch {
                        val faceResult = runCatching {
                            val options = FaceDetectorOptions.Builder()
                                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                                .build()
                            val detector = FaceDetection.getClient(options)
                            try {
                                detector.process(InputImage.fromBitmap(src, 0)).awaitResult().orEmpty()
                            } finally {
                                detector.close()
                            }
                        }
                        val face = faceResult.getOrNull()?.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                        if (face == null) {
                            status = faceResult.exceptionOrNull()?.message?.let { "Face detection failed: $it" }
                                ?: "No face found. Use a clear, front-facing, well-lit photo."
                            busy = false
                            return@launch
                        }

                        var cut: Bitmap? = null
                        var note = ""
                        if (aiOn) {
                            status = if (AiBackgroundRemover.isReady(context)) "Removing the background…"
                            else "Downloading the AI model (about 5 MB, one time)…"
                            cut = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (!AiBackgroundRemover.isReady(context)) {
                                        AiBackgroundRemover.download(context)?.let { error(it) }
                                    }
                                    AiBackgroundRemover.removeBackground(context, src)
                                }.getOrElse { note = " (AI background unavailable: ${it.message}; original background kept)"; null }
                            }
                        }
                        val photo = withContext(Dispatchers.Default) { composePhoto(cut ?: src, face, outW, outH, frac, bg) }
                        result = photo
                        status = "Photo ready: $outW × $outH px$note"
                        busy = false
                    }
                }
            ) { Text("Make photo") }
        }

        val photo = result
        if (photo != null) {
            Image(
                bitmap = photo.asImageBitmap(),
                contentDescription = "Result",
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
            )
            Text("Save as")
            FormatSelector(selected = format, onSelect = { format = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = targetText, onValueChange = { v -> targetText = v.filter { it.isDigit() || it == '.' } },
                    label = { Text("Target size (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f)
                )
                UnitSelector(useMb = useMb, onChange = { useMb = it })
            }
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val target = targetText.toDoubleOrNull()?.let { (it * if (useMb) 1048576.0 else 1024.0).toLong() }
                        val msg = withContext(Dispatchers.IO) {
                            val r = ImageResizer.encode(photo, null, null, format, target)
                            val name = "id_photo_${FileUtils.timestamp()}.${format.ext}"
                            val saved = FileUtils.saveToDownloads(context, name, format.mime) { it.write(r.bytes) }
                            if (saved == null) "Save failed: ${FileUtils.lastError ?: "unknown error"}" else {
                                val note = if (!r.reachedTarget) " (target size not reachable at this pixel size)" else ""
                                "Saved $name — ${FileUtils.formatSize(r.bytes.size.toLong())}$note"
                            }
                        }
                        status = msg
                        busy = false
                    }
                }
            ) { Text("Save photo to Downloads") }

            Text("Printable A4 sheet")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4, 6, 8, 12, 20).forEach { n ->
                    FilterChip(selected = copies == n, onClick = { copies = n }, label = { Text("$n") })
                }
            }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                val sheet = buildSheet(photo, copies)
                                val saved = FileUtils.saveToDownloads(
                                    context, "photo_sheet_${FileUtils.timestamp()}.pdf", "application/pdf"
                                ) { out ->
                                    JpegPdfWriter(context, 0.93f).use { w -> w.addPage(sheet, 595f, 842f); w.save(out) }
                                }
                                sheet.recycle()
                                saved != null
                            }.getOrDefault(false)
                        }
                        status = if (ok) "A4 sheet saved to Downloads/UniversalConverter. Print at 100% scale." else "Could not create the sheet."
                        busy = false
                    }
                }
            ) { Text("Save A4 sheet (PDF)") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Check your form's rules (size, background colour, face position). The photo is made at 300 dpi.")
    }
}
