package com.universalconverter.app.tools.pdf

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.LabeledSlider
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun A4SheetScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var slots by remember { mutableStateOf<List<Bitmap?>>(listOf(null, null)) }
    var pendingSlot by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(A4Mode.CARD_SIZE) }
    var scalePct by remember { mutableFloatStateOf(100f) }
    var guides by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val slot = pendingSlot
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { PdfEngine.loadImageOrFirstPdfPage(context, uri) }
                if (bmp == null) {
                    status = "Could not load this file."
                } else {
                    slots = slots.toMutableList().also { it[slot] = bmp }
                    status = ""
                }
            }
        }
    }

    val labels = listOf("Front / Image 1 (top)", "Back / Image 2 (bottom)")

    ToolScaffold(title = "A4 ID Card / Dual Page Sheet", mode = ToolMode.OFFLINE, onBack = onBack) {
        slots.forEachIndexed { index, bmp ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(labels[index], style = MaterialTheme.typography.titleSmall)
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = labels[index],
                            modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)
                        )
                    }
                    OutlinedButton(onClick = {
                        pendingSlot = index
                        picker.launch(arrayOf("image/*", "application/pdf"))
                    }) { Text(if (bmp == null) "Choose image or PDF" else "Replace") }
                }
            }
        }

        Text("Layout")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            A4Mode.entries.forEach { m ->
                FilterChip(selected = m == mode, onClick = { mode = m }, label = { Text(m.label) })
            }
        }
        if (mode == A4Mode.CARD_SIZE) {
            LabeledSlider(
                "Card scale: ${scalePct.roundToInt()}% (100% = real card size)",
                scalePct, 80f..130f, { scalePct = it }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Switch(checked = guides, onCheckedChange = { guides = it })
            Text("Draw dashed cutting guides")
        }

        Button(
            enabled = slots.any { it != null } && !busy,
            onClick = {
                val images = slots.filterNotNull()
                busy = true
                status = ""
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val saved = FileUtils.saveToDownloads(
                                context, "a4_sheet_${FileUtils.timestamp()}.pdf", "application/pdf"
                            ) { out ->
                                PdfEngine.buildA4Sheet(context, images, out, mode, scalePct / 100f, guides)
                            }
                            saved != null
                        }.getOrDefault(false)
                    }
                    status = if (ok) "A4 sheet saved to Downloads/UniversalConverter. Print at 100% scale (no 'fit to page')."
                    else "Could not create the sheet."
                    busy = false
                }
            }
        ) { Text("Create A4 PDF") }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
    }
}
