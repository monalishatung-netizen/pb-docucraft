package com.universalconverter.app.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.universalconverter.app.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolCategory
import com.universalconverter.app.core.model.ToolId
import com.universalconverter.app.core.model.ToolItem
import com.universalconverter.app.core.model.ToolRegistry
import com.universalconverter.app.core.ui.ComingSoonBadge
import com.universalconverter.app.core.ui.ModeBadge
import com.universalconverter.app.tools.daily.AgeCalculatorScreen
import com.universalconverter.app.tools.doc.PdfWordScreen
import com.universalconverter.app.tools.edit.PdfEditScreen
import com.universalconverter.app.tools.image.BgEraseScreen
import com.universalconverter.app.tools.image.ImageResizeScreen
import com.universalconverter.app.tools.image.SignatureCropScreen
import com.universalconverter.app.tools.ocr.HandwrittenScreen
import com.universalconverter.app.tools.ocr.InkWriteScreen
import com.universalconverter.app.tools.edit.PdfInsightScreen
import com.universalconverter.app.tools.idphoto.IdPhotoScreen
import com.universalconverter.app.tools.image.UpscaleScreen
import com.universalconverter.app.tools.ocr.OcrPdfScreen
import com.universalconverter.app.tools.privacy.BlurFaceScreen
import com.universalconverter.app.tools.translate.TranslatePdfScreen
import com.universalconverter.app.tools.image.EnhanceScreen
import com.universalconverter.app.tools.privacy.MaskScreen
import com.universalconverter.app.tools.qr.QrScreen
import com.universalconverter.app.tools.table.TableExcelScreen
import com.universalconverter.app.tools.translate.TranslateScreen
import com.universalconverter.app.tools.voice.VoiceTypeScreen
import com.universalconverter.app.tools.pdf.A4SheetScreen
import com.universalconverter.app.tools.pdf.CompressPdfScreen
import com.universalconverter.app.tools.pdf.MergePdfScreen
import com.universalconverter.app.tools.pdf.PdfToImageScreen
import com.universalconverter.app.tools.pdf.SplitPdfScreen
import com.universalconverter.app.tools.scan.ScanToPdfScreen

/**
 * Single entry point. Embed in any host app with:
 *     ConverterHubScreen(onExit = { navController.popBackStack() })
 * Internal navigation is state based, so no NavHost/route setup is needed in the host.
 */
@Composable
fun ConverterHubScreen(
    modifier: Modifier = Modifier,
    onExit: (() -> Unit)? = null
) {
    var openTool by rememberSaveable { mutableStateOf<ToolId?>(null) }

    BackHandler(enabled = openTool != null) { openTool = null }
    BackHandler(enabled = openTool == null && onExit != null) { onExit?.invoke() }

    val close = { openTool = null }

    when (openTool) {
        null -> HubContent(modifier, onExit) { openTool = it }
        ToolId.MERGE_PDF -> MergePdfScreen(onBack = close)
        ToolId.SPLIT_PDF -> SplitPdfScreen(onBack = close)
        ToolId.EDIT_PDF -> PdfEditScreen(onBack = close)
        ToolId.SCAN_TO_PDF -> ScanToPdfScreen(onBack = close)
        ToolId.PDF_TO_IMAGE -> PdfToImageScreen(onBack = close)
        ToolId.A4_SHEET -> A4SheetScreen(onBack = close)
        ToolId.COMPRESS_PDF -> CompressPdfScreen(onBack = close)
        ToolId.PDF_WORD -> PdfWordScreen(onBack = close)
        ToolId.HANDWRITTEN_TO_PDF -> HandwrittenScreen(onBack = close)
        ToolId.INK_WRITE -> InkWriteScreen(onBack = close)
        ToolId.IMAGE_RESIZE -> ImageResizeScreen(onBack = close)
        ToolId.FORMAT_CONVERT -> ImageResizeScreen(title = "Image Format Converter", onBack = close)
        ToolId.BG_ERASE -> BgEraseScreen(onBack = close)
        ToolId.SIGNATURE -> SignatureCropScreen(onBack = close)
        ToolId.AGE_CALC -> AgeCalculatorScreen(onBack = close)
        ToolId.ID_PHOTO -> IdPhotoScreen(onBack = close)
        ToolId.MASK_ID -> MaskScreen(onBack = close)
        ToolId.ENHANCE -> EnhanceScreen(onBack = close)
        ToolId.TABLE_EXCEL -> TableExcelScreen(onBack = close)
        ToolId.TRANSLATE -> TranslateScreen(onBack = close)
        ToolId.QR_CODE -> QrScreen(onBack = close)
        ToolId.VOICE_TYPE -> VoiceTypeScreen(onBack = close)
        ToolId.TRANSLATE_PDF -> TranslatePdfScreen(onBack = close)
        ToolId.OCR_PDF -> OcrPdfScreen(onBack = close)
        ToolId.PDF_INSIGHT -> PdfInsightScreen(onBack = close)
        ToolId.BLUR_FACE -> BlurFaceScreen(onBack = close)
        ToolId.UPSCALE -> UpscaleScreen(onBack = close)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubContent(
    modifier: Modifier,
    onExit: (() -> Unit)?,
    onOpen: (ToolId) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf<ToolCategory?>(null) }
    val tools = ToolRegistry.all.filter { filter == null || it.category == filter }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(
                            painter = painterResource(R.drawable.pb_docucraft_logo),
                            contentDescription = "PB Docucraft",
                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Text("PB Docucraft")
                    }
                },
                navigationIcon = {
                    if (onExit != null) {
                        IconButton(onClick = onExit) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") })
                ToolCategory.entries.forEach { c ->
                    FilterChip(selected = filter == c, onClick = { filter = c }, label = { Text(c.label) })
                }
            }
            Text(
                "Offline = works without internet. Free Online / Open-Source = uses a free open-source pipeline.",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(tools, key = { it.id.name }) { item ->
                    ToolCard(item) { onOpen(item.id) }
                }
            }
        }
    }
}

@Composable
private fun ToolCard(item: ToolItem, onClick: () -> Unit) {
    Card(onClick = onClick, enabled = item.available, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text(item.description, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeBadge(item.mode)
                if (!item.available) ComingSoonBadge()
            }
        }
    }
}
