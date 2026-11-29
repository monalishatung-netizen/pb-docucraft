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

@Composable
fun UpscaleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var scale by remember { mutableIntStateOf(2) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var progress by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(OutFormat.JPG) }
    var targetText by remember { mutableStateOf("") }
    var useMb by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 1600) }
                if (bmp == null) status = "Could not load this image." else { source = bmp; result = null; status = "${bmp.width} × ${bmp.height} px loaded." }
            }
        }
    }

    val src = source

    ToolScaffold(title = "AI Upscale (Real-ESRGAN)", mode = ToolMode.ONLINE, onBack = onBack) {
        Button(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if (src == null) "Choose image" else "Change image") }

        if (src != null) {
            Text("Enlarge by")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 4).forEach { s -> FilterChip(selected = scale == s, onClick = { scale = s; result = null }, label = { Text("${s}×") }) }
            }
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    result = null
                    val s = scale
                    scope.launch {
                        val r = runCatching {
                            if (!AiUpscaler.isReady(context)) {
                                status = "Downloading the AI model (about 5 MB, one time)…"
                                withContext(Dispatchers.IO) { AiUpscaler.download(context) }?.let { error(it) }
                            }
                            status = "Enhancing…"
                            withContext(Dispatchers.Default) {
                                AiUpscaler.upscale(context, src, s) { done, total -> progress = "Tile $done / $total" }
                            }
                        }
                        r.onSuccess { result = it; status = "Done: ${it.width} × ${it.height} px" }
                            .onFailure { status = "AI upscale failed: ${it.message}" }
                        progress = ""
                        busy = false
                    }
                }
            ) { Text("Upscale with AI") }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (progress.isNotBlank()) Text(progress)

        val out = result
        if (out != null) {
            val shown = remember(out) {
                val k = 1600f / maxOf(out.width, out.height)
                if (k < 1f) Bitmap.createScaledBitmap(out, (out.width * k).toInt(), (out.height * k).toInt(), true) else out
            }
            Image(bitmap = shown.asImageBitmap(), contentDescription = "Result", modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp))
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
                            val name = "upscaled_${FileUtils.timestamp()}.${format.ext}"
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
        NoteText("It works in small tiles, so big photos take a while (tens of seconds to a few minutes on a normal phone). AI adds plausible detail; it cannot rescue a photo that is completely out of focus.")
    }
}
