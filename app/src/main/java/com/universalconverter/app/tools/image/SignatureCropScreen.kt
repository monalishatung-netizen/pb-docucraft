package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun SignatureCropScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var cl by remember { mutableFloatStateOf(0f) }
    var ct by remember { mutableFloatStateOf(0f) }
    var cr by remember { mutableFloatStateOf(0f) }
    var cb by remember { mutableFloatStateOf(0f) }
    var threshold by remember { mutableFloatStateOf(150f) }
    var autoTrim by remember { mutableStateOf(true) }
    var widthText by remember { mutableStateOf("") }
    var heightText by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 1600) }
                if (bmp == null) status = "Could not load this image." else {
                    source = bmp
                    status = ""
                }
            }
        }
    }

    val src = source
    val processed by produceState<Bitmap?>(null, src, cl, ct, cr, cb, threshold, autoTrim) {
        value = src?.let {
            withContext(Dispatchers.Default) {
                SignatureProcessor.process(it, cl, ct, cr, cb, threshold.roundToInt(), autoTrim)
            }
        }
    }

    ToolScaffold(title = "Signature Crop & Clean", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }) {
            Text(if (src == null) "Choose signature photo" else "Change photo")
        }

        if (src != null) {
            Text("Crop (trim each side)")
            LabeledSlider("Left: ${(cl * 100).roundToInt()}%", cl, 0f..0.8f, { cl = it })
            LabeledSlider("Top: ${(ct * 100).roundToInt()}%", ct, 0f..0.8f, { ct = it })
            LabeledSlider("Right: ${(cr * 100).roundToInt()}%", cr, 0f..0.8f, { cr = it })
            LabeledSlider("Bottom: ${(cb * 100).roundToInt()}%", cb, 0f..0.8f, { cb = it })
            LabeledSlider(
                "Clean threshold: ${threshold.roundToInt()} (higher keeps more ink)",
                threshold, 60f..230f, { threshold = it }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = autoTrim, onCheckedChange = { autoTrim = it })
                Text("Auto-trim empty space around the signature")
            }

            val result = processed
            if (result != null) {
                Text("Preview: ${result.width} × ${result.height} px")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(8.dp)
                ) {
                    Image(
                        bitmap = result.asImageBitmap(),
                        contentDescription = "Processed signature",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)
                    )
                }

                Text("Output size for the form (leave blank to keep as is)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { v -> widthText = v.filter { it.isDigit() } },
                        label = { Text("Width (px)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { v -> heightText = v.filter { it.isDigit() } },
                        label = { Text("Height (px)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = targetText,
                        onValueChange = { v -> targetText = v.filter { it.isDigit() || it == '.' } },
                        label = { Text("Target size") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    UnitSelector(useMb = useMb, onChange = { useMb = it })
                }
                FormatSelector(selected = format, onSelect = { format = it })
                NoteText("JPG gets a white background. Use PNG/WEBP to keep the signature transparent.")

                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val targetBytes = targetText.toDoubleOrNull()
                                ?.let { (it * if (useMb) 1024.0 * 1024.0 else 1024.0).toLong() }
                            val outcome = withContext(Dispatchers.IO) {
                                val r = ImageResizer.encode(
                                    result, widthText.toIntOrNull(), heightText.toIntOrNull(),
                                    format, targetBytes
                                )
                                val name = "signature_${FileUtils.timestamp()}.${format.ext}"
                                val uri = FileUtils.saveToDownloads(context, name, format.mime) { it.write(r.bytes) }
                                Triple(r, uri, name)
                            }
                            val (r, uri, name) = outcome
                            status = if (uri == null) "Save failed: ${FileUtils.lastError ?: "unknown error"}" else {
                                val kb = "%.1f".format(r.bytes.size / 1024.0)
                                val note = if (!r.reachedTarget) " (Target not reachable at this size.)" else ""
                                "Saved to Downloads/UniversalConverter/$name — ${r.width}×${r.height}, $kb KB.$note"
                            }
                            busy = false
                        }
                    }
                ) { Text("Save to Downloads") }
            }
        }
        StatusText(status)
    }
}
