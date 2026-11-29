package com.universalconverter.app.tools.pdf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class PdfItem(val uri: Uri, val name: String, val pages: Int)

@Composable
fun MergePdfScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<PdfItem>() }
    var quality by remember { mutableStateOf(PdfQuality.STANDARD) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val added = withContext(Dispatchers.IO) {
                    uris.mapNotNull { u ->
                        runCatching {
                            PdfItem(u, FileUtils.displayName(context, u), PdfEngine.pageCount(context, u))
                        }.getOrNull()
                    }
                }
                items.addAll(added)
                status = if (added.size < uris.size) "Some files could not be read as PDF." else ""
            }
        }
    }

    ToolScaffold(title = "Merge PDF", mode = ToolMode.OFFLINE, onBack = onBack) {
        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) { Text("Add PDFs") }

        items.forEachIndexed { index, item ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${index + 1}. ${item.name}", style = MaterialTheme.typography.bodyLarge)
                        Text("${item.pages} pages", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(enabled = index > 0, onClick = { items.add(index - 1, items.removeAt(index)) }) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(
                        enabled = index < items.lastIndex,
                        onClick = { items.add(index + 1, items.removeAt(index)) }
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down")
                    }
                    IconButton(onClick = { items.removeAt(index) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove")
                    }
                }
            }
        }

        if (items.isNotEmpty()) {
            Text("Total pages: ${items.sumOf { it.pages }}")
            Text("Fallback quality (only used if a file can't be merged losslessly)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdfQuality.entries.forEach { q ->
                    FilterChip(selected = q == quality, onClick = { quality = q }, label = { Text(q.label) })
                }
            }
        }

        Button(
            enabled = items.size >= 2 && !busy,
            onClick = {
                busy = true
                status = ""
                val snapshot = items.map { it.uri }
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val uri = FileUtils.saveToDownloads(
                                context, "merged_${FileUtils.timestamp()}.pdf", "application/pdf"
                            ) { out -> PdfEngine.merge(context, snapshot, quality, out) }
                            uri != null
                        }.getOrDefault(false)
                    }
                    status = if (ok) "Merged PDF saved to Downloads/UniversalConverter." else "Merge failed."
                    busy = false
                }
            }
        ) { Text("Merge & Save") }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StatusText(status)
        NoteText("Text and links are preserved. Encrypted/unsupported files fall back to an image-based merge.")
    }
}
