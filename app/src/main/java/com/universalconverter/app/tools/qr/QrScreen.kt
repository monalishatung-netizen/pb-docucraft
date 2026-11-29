package com.universalconverter.app.tools.qr

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.core.util.awaitResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun makeQr(text: String, size: Int): Bitmap {
    val hints = mapOf(
        EncodeHintType.MARGIN to 2,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val px = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
fun QrScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var createMode by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("") }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                status = "Reading…"
                val r = runCatching {
                    val bmp = withContext(Dispatchers.IO) { FileUtils.loadBitmap(context, uri, 2000) } ?: error("Could not load the image")
                    val scanner = BarcodeScanning.getClient()
                    try {
                        scanner.process(InputImage.fromBitmap(bmp, 0)).awaitResult().orEmpty().mapNotNull { it.rawValue }
                    } finally {
                        scanner.close()
                    }
                }
                r.onSuccess {
                    scanned = it.joinToString("\n")
                    status = if (it.isEmpty()) "No QR code or barcode found in that image." else "Found ${it.size} code(s)."
                }.onFailure { status = it.message ?: "Could not read the code." }
            }
        }
    }

    ToolScaffold(title = "QR & Barcode", mode = ToolMode.OFFLINE, onBack = onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !createMode, onClick = { createMode = false }, label = { Text("Scan") })
            FilterChip(selected = createMode, onClick = { createMode = true }, label = { Text("Create QR") })
        }

        if (!createMode) {
            Button(onClick = {
                GmsBarcodeScanning.getClient(context).startScan()
                    .addOnSuccessListener { code -> scanned = code.rawValue.orEmpty(); status = "Scanned." }
                    .addOnFailureListener { status = "Scanner not available (${it.message}). Use 'From photo'." }
            }) { Text("Scan with camera") }
            OutlinedButton(onClick = { gallery.launch("image/*") }) { Text("Read from photo") }

            if (scanned.isNotBlank()) {
                OutlinedTextField(
                    value = scanned, onValueChange = { scanned = it },
                    label = { Text("Result") }, minLines = 3, modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(scanned)); status = "Copied." }) { Text("Copy") }
                    val link = scanned.trim()
                    if (link.startsWith("http://") || link.startsWith("https://")) {
                        Button(onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }) { Text("Open link") }
                    }
                }
            }
            NoteText("Live camera scanning uses Google Play services (no camera permission needed in this app).")
        } else {
            OutlinedTextField(
                value = text, onValueChange = { text = it; qr = null },
                label = { Text("Text, link, UPI id, phone…") }, minLines = 3, modifier = Modifier.fillMaxWidth()
            )
            Button(enabled = text.isNotBlank(), onClick = {
                qr = runCatching { makeQr(text, 900) }.getOrElse { status = "Could not create: ${it.message}"; null }
            }) { Text("Create QR") }

            val bmp = qr
            if (bmp != null) {
                Image(bitmap = bmp.asImageBitmap(), contentDescription = "QR code", modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp))
                Button(onClick = {
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            FileUtils.saveToDownloads(context, "qr_${FileUtils.timestamp()}.png", "image/png") {
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                        }
                        status = if (saved != null) "Saved to Downloads/UniversalConverter." else "Save failed: ${FileUtils.lastError ?: "unknown error"}"
                    }
                }) { Text("Save PNG") }
            }
        }
        StatusText(status)
    }
}
