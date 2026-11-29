package com.universalconverter.app.tools.privacy

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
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
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.OutFormat
import com.universalconverter.app.core.util.awaitResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class FaceEffect(val label: String) { PIXELATE("Pixelate"), BLUR("Blur"), BLACK("Black box") }

private fun applyEffect(src: Bitmap, faces: List<Rect>, effect: FaceEffect, strength: Float): Bitmap {
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    for (f in faces) {
        val padX = (f.width() * 0.15f).roundToInt()
        val padY = (f.height() * 0.2f).roundToInt()
        val l = max(0, f.left - padX)
        val t = max(0, f.top - padY)
        val r = min(out.width, f.right + padX)
        val b = min(out.height, f.bottom + padY)
        val w = r - l
        val h = b - t
        if (w < 4 || h < 4) continue
        when (effect) {
            FaceEffect.BLACK -> canvas.drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), Paint().apply { color = Color.BLACK })
            FaceEffect.PIXELATE -> {
                val block = max(4f, strength * max(w, h) / 6f)
                val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(out, l, t, w, h), max(2, (w / block).toInt()), max(2, (h / block).toInt()), true)
                val back = Bitmap.createScaledBitmap(small, w, h, false)
                canvas.drawBitmap(back, l.toFloat(), t.toFloat(), null)
            }
            FaceEffect.BLUR -> {
                var region = Bitmap.createBitmap(out, l, t, w, h)
                val f1 = max(2f, strength * 12f)
                region = Bitmap.createScaledBitmap(region, max(2, (w / f1).toInt()), max(2, (h / f1).toInt()), true)
                region = Bitmap.createScaledBitmap(region, w, h, true)
                canvas.drawBitmap(region, l.toFloat(), t.toFloat(), null)
            }
        }
    }
    return out
}

@Composable
fun BlurFaceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var faces by remember { mutableStateOf<List<Rect>>(emptyList()) }
    var effect by remember { mutableStateOf(FaceEffect.PIXELATE) }
    var strength by remember { mutableFloatStateOf(0.6f) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Finding faces…"
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2400) }
                if (bmp == null) {
                    status = "Could not load this image."
                } else {
                    source = bmp
                    val r = runCatching {
                        val detector = FaceDetection.getClient(
                            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build()
                        )
                        try {
                            detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult().orEmpty().map { it.boundingBox }
                        } finally {
                            detector.close()
                        }
                    }
                    r.onSuccess { faces = it; status = if (it.isEmpty()) "No faces found." else "${it.size} face(s) found." }
                        .onFailure { faces = emptyList(); status = "Face detection failed: ${it.message}" }
                }
                busy = false
            }
        }
    }

    val src = source
    val preview = remember(src, faces, effect, strength) { src?.let { applyEffect(it, faces, effect, strength) } }

    ToolScaffold(title = "Blur Faces", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if (src == null) "Choose photo" else "Change photo") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (src != null && preview != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FaceEffect.entries.forEach { e -> FilterChip(selected = e == effect, onClick = { effect = e }, label = { Text(e.label) }) }
            }
            if (effect != FaceEffect.BLACK) LabeledSlider("Strength", strength, 0.2f..1.0f, { strength = it })
            Image(bitmap = preview.asImageBitmap(), contentDescription = "Preview", modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp))
            FormatSelector(selected = format, onSelect = { format = it }, options = listOf(OutFormat.JPG, OutFormat.PNG))
            Button(
                enabled = !busy && faces.isNotEmpty(),
                onClick = {
                    scope.launch {
                        val name = "blurred_${FileUtils.timestamp()}.${format.ext}"
                        val saved = withContext(Dispatchers.IO) {
                            FileUtils.saveToDownloads(context, name, format.mime) { preview.compress(format.compressFormat(), 92, it) }
                        }
                        status = if (saved != null) "Saved $name to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                    }
                }
            ) { Text("Save photo") }
        }
        StatusText(status)
        NoteText("Check every face in the result. Side-on, tiny or covered faces can be missed by automatic detection.")
    }
}
