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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlin.math.max

@Composable
fun EnhanceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var shadow by remember { mutableStateOf(true) }
    var sharpen by remember { mutableFloatStateOf(0.6f) }
    var upscale by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2000) }
                if (bmp == null) status = "Could not load this image." else { source = bmp; result = null; status = "" }
            }
        }
    }

    val src = source

    ToolScaffold(title = "Photo Enhance & Shadow Cleaner", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if (src == null) "Choose image" else "Change image") }

        if (src != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = shadow, onCheckedChange = { shadow = it })
                Text("Remove shadows / even out the paper colour")
            }
            LabeledSlider("Sharpen: ${"%.1f".format(sharpen)}", sharpen, 0f..1.5f, { sharpen = it })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = upscale, onCheckedChange = { upscale = it })
                Text("Make 2× bigger (smooth upscale)")
            }
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "Enhancing…"
                    val doShadow = shadow
                    val amount = sharpen
                    val up = upscale
                    scope.launch {
                        result = withContext(Dispatchers.Default) {
                            var base = src
                            if (up && max(base.width, base.height) > 1500) {
                                val k = 1500f / max(base.width, base.height)
                                base = Bitmap.createScaledBitmap(base, (base.width * k).toInt(), (base.height * k).toInt(), true)
                            }
                            PhotoEnhancer.enhance(base, doShadow, amount, up)
                        }
                        status = "Done."
                        busy = false
                    }
                }
            ) { Text("Enhance") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        val out = result
        if (out != null) {
            Image(bitmap = out.asImageBitmap(), contentDescription = "Result", modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp))
            FormatSelector(selected = format, onSelect = { format = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = targetText, onValueChange = { v -> targetText = v.filter { it.isDigit() || it == '.' } },
                    label = { Text("Target size (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f)
                )
                UnitSelector(useMb = useMb, onChange = { useMb = it })
            }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val target = targetText.toDoubleOrNull()?.let { (it * if (useMb) 1048576.0 else 1024.0).toLong() }
                        val msg = withContext(Dispatchers.IO) {
                            val r = ImageResizer.encode(out, null, null, format, target)
                            val name = "enhanced_${FileUtils.timestamp()}.${format.ext}"
                            val saved = FileUtils.saveToDownloads(context, name, format.mime) { it.write(r.bytes) }
                            if (saved == null) "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                            else "Saved $name — ${FileUtils.formatSize(r.bytes.size.toLong())}"
                        }
                        status = msg
                        busy = false
                    }
                }
            ) { Text("Save to Downloads") }
        }
        StatusText(status)
        NoteText("This is classical image processing (not AI): it cleans shadows and sharpens, but it cannot invent detail that is not in a blurry photo.")
    }
}
