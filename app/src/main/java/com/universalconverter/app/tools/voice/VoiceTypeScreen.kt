package com.universalconverter.app.tools.voice

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.NoteText
import com.universalconverter.app.core.ui.StatusText
import com.universalconverter.app.core.ui.ToolScaffold
import com.universalconverter.app.core.util.FileUtils
import com.universalconverter.app.tools.doc.TextPdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val voiceLanguages = listOf("Bangla" to "bn-IN", "English" to "en-IN", "Hindi" to "hi-IN")

@Composable
fun VoiceTypeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var langIdx by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                text = if (text.isBlank()) spoken else "$text $spoken"
                status = "Added. Tap 'Speak' again to continue."
            } else status = "Nothing was heard."
        }
    }

    ToolScaffold(title = "Voice Typing", mode = ToolMode.ONLINE, onBack = onBack) {
        Text("Language")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            voiceLanguages.forEachIndexed { i, (label, _) ->
                FilterChip(selected = i == langIdx, onClick = { langIdx = i }, label = { Text(label) })
            }
        }
        Button(onClick = {
            val tag = voiceLanguages[langIdx].second
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now")
            }
            try {
                launcher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                status = "No speech service found on this phone. Install or enable Google voice typing."
            }
        }) { Text("Speak") }

        OutlinedTextField(
            value = text, onValueChange = { text = it },
            label = { Text("Typed text (editable)") }, minLines = 6, modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = text.isNotBlank(), onClick = { clipboard.setText(AnnotatedString(text)); status = "Copied." }) { Text("Copy") }
            OutlinedButton(enabled = text.isNotBlank(), onClick = { text = "" }) { Text("Clear") }
            Button(enabled = text.isNotBlank(), onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val saved = FileUtils.saveToDownloads(context, "voice_${FileUtils.timestamp()}.pdf", "application/pdf") { out ->
                                TextPdfWriter.write(text, out, 14f)
                            }
                            saved != null
                        }.getOrDefault(false)
                    }
                    status = if (ok) "PDF saved to Downloads/UniversalConverter." else "Could not create the PDF."
                }
            }) { Text("Save as PDF") }
        }
        StatusText(status)
        NoteText("Uses your phone's own speech service. Bangla and Hindi may need an internet connection unless the offline language pack is installed in Google settings.")
    }
}
