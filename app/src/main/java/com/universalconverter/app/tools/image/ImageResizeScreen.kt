package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.FormatSelector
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
fun ImageResizeScreen(
    title: String = "Image Resize & Target Size",
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var widthText by remember { mutableStateOf("") }
    var heightText by remember { mutableStateOf("") }
    var lockRatio by remember { mutableStateOf(true) }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri) }
                if (bmp == null) {
                    status = "Could not load this image."
                } else {
                    bitmap = bmp
                    widthText = bmp.width.toString()
                    heightText = bmp.height.toString()
                    status = ""
                }
            }
        }
    }

    val bmp = bitmap

    ToolScaffold(title = title, mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }) {
            Text(if (bmp == null) "Choose image" else "Change image")
        }

        if (bmp != null) {
            Text("Original: ${bmp.width} × ${bmp.height} px")
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Selected image",
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = widthText,
                    onValueChange = { v ->
                        widthText = v.filter { it.isDigit() }
                        if (lockRatio) {
                            widthText.toIntOrNull()?.let {
                                heightText = (it * bmp.height / bmp.width.toFloat())
                                    .roundToInt().coerceAtLeast(1).toString()
                            }
                        }
                    },
                    label = { Text("Width (px)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = heightText,
                    onValueChange = { v ->
                        heightText = v.filter { it.isDigit() }
                        if (lockRatio) {
                            heightText.toIntOrNull()?.let {
                                widthText = (it * bmp.width / bmp.height.toFloat())
                                    .roundToInt().coerceAtLeast(1).toString()
                            }
                        }
                    },
                    label = { Text("Height (px)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = lockRatio, onCheckedChange = { lockRatio = it })
                Text("Lock aspect ratio")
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

            Text("Output format")
            FormatSelector(selected = format, onSelect = { format = it })
            NoteText("Target size works with JPG/WEBP. PNG is lossless, so its size depends only on the dimensions.")

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        val w = widthText.toIntOrNull()
                        val h = heightText.toIntOrNull()
                        if (w == null || h == null || w <= 0 || h <= 0) {
                            status = "Enter a valid width and height."
                            return@Button
                        }
                        val targetBytes = targetText.toDoubleOrNull()
                            ?.let { (it * if (useMb) 1024.0 * 1024.0 else 1024.0).toLong() }
                        busy = true
                        status = ""
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                val r = ImageResizer.encode(bmp, w, h, format, targetBytes)
                                val name = "image_${FileUtils.timestamp()}.${format.ext}"
                                val uri = FileUtils.saveToDownloads(context, name, format.mime) { it.write(r.bytes) }
                                Triple(r, uri, name)
                            }
                            val (r, uri, name) = outcome
                            status = if (uri == null) {
                                "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            } else {
                                val kb = "%.1f".format(r.bytes.size / 1024.0)
                                val note = if (!r.reachedTarget)
                                    " (Target not reachable at this width×height; this is the smallest possible.)" else ""
                                "Saved to Downloads/UniversalConverter/$name — ${r.width}×${r.height}, $kb KB, quality ${r.quality}.$note"
                            }
                            busy = false
                        }
                    }
                ) { Text("Process & Save to Downloads") }
                if (busy) CircularProgressIndicator(modifier = Modifier.heightIn(max = 28.dp))
            }
        }
        StatusText(status)
    }
}
