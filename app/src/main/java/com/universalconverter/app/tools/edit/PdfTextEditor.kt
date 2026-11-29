package com.universalconverter.app.tools.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.universalconverter.app.tools.pdf.PdfEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class LineEdit(val page: Int, val index: Int, val newText: String)

/**
 * In-place text editing on top of PDFBox:
 *  1. the old line is covered with the sampled page background colour,
 *  2. the new text is written at the same position, size and (sampled) colour,
 *     using the original font when it can encode the text, else the closest standard font,
 *     else (Bangla/Hindi/other scripts) a properly shaped system-font rendering.
 *  3. optionally the edited pages are flattened to images so the old text is gone for good.
 */
object PdfTextEditor {

    private const val SHOT_SCALE = 2f
    private const val BITMAP_TEXT_SCALE = 4f

    fun apply(context: Context, uri: Uri, edits: List<LineEdit>, flattenEdited: Boolean): ByteArray {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open PDF")
        val doc = input.use { PDDocument.load(it) }
        try {
            val infos = PdfTextExtractor.collect(doc)
            val byPage = edits.groupBy { it.page }

            for ((pageIdx, pageEdits) in byPage) {
                val page = doc.getPage(pageIdx)
                val box = page.cropBox
                val shot = PdfEngine.renderPageBitmap(context, uri, pageIdx, SHOT_SCALE)
                try {
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        for (e in pageEdits) {
                            val info = infos[pageIdx]?.getOrNull(e.index) ?: continue
                            drawEdit(doc, cs, shot, info, e.newText, box)
                        }
                    }
                } finally {
                    shot.recycle()
                }
            }

            val bos = ByteArrayOutputStream()
            if (flattenEdited && byPage.isNotEmpty()) {
                val tmp = File(context.cacheDir, "edit_tmp_${System.nanoTime()}.pdf")
                try {
                    doc.save(tmp)
                    val fin = PDDocument()
                    try {
                        for (i in 0 until doc.numberOfPages) {
                            if (byPage.containsKey(i)) {
                                val box = doc.getPage(i).cropBox
                                val bmp = PdfEngine.renderPageFromFile(tmp, i, 300f / 72f)
                                bmp.setHasAlpha(false)
                                val np = PDPage(PDRectangle(box.width, box.height))
                                fin.addPage(np)
                                val img = JPEGFactory.createFromImage(fin, bmp, 0.92f)
                                PDPageContentStream(fin, np).use { it.drawImage(img, 0f, 0f, box.width, box.height) }
                                bmp.recycle()
                            } else {
                                fin.importPage(doc.getPage(i))
                            }
                        }
                        fin.save(bos)
                    } finally {
                        fin.close()
                    }
                } finally {
                    tmp.delete()
                }
            } else {
                doc.save(bos)
            }
            return bos.toByteArray()
        } finally {
            doc.close()
        }
    }

    fun preview(context: Context, uri: Uri, edits: List<LineEdit>, page: Int): Bitmap {
        val bytes = apply(context, uri, edits.filter { it.page == page }, false)
        val tmp = File(context.cacheDir, "preview_${System.nanoTime()}.pdf")
        try {
            tmp.writeBytes(bytes)
            return PdfEngine.renderPageFromFile(tmp, page, SHOT_SCALE)
        } finally {
            tmp.delete()
        }
    }

    // ------------------------------------------------------------------ drawing

    private fun drawEdit(
        doc: PDDocument,
        cs: PDPageContentStream,
        shot: Bitmap,
        info: LineInfo,
        newText: String,
        box: PDRectangle
    ) {
        val ln = info.line
        val pageH = box.height
        val ox = box.lowerLeftX
        val oy = box.lowerLeftY

        val l = max(0f, ln.x - 1.5f)
        val t = max(0f, ln.top - 1f)
        val r = min(ln.pageWidth, ln.right + 1.5f)
        val b = min(ln.pageHeight, ln.bottom + 1f)

        val (bg, fg) = ColorSampler.sample(shot, SHOT_SCALE, l, t, r, b)

        // 1) cover the old text
        cs.setNonStrokingColor(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f)
        cs.addRect(ox + l, oy + pageH - b, r - l, b - t)
        cs.fill()

        if (newText.isBlank()) return

        val x = ox + ln.x
        val baselinePdf = oy + pageH - ln.baseline
        val avail = max(20f, ln.pageWidth - ln.x - 6f)

        // 2a) original font, when it is a simple non-subset font that can encode the text
        val orig: PDFont? = info.font
        if (orig != null && orig !is PDType0Font && !orig.name.contains('+')) {
            val w = runCatching { orig.getStringWidth(newText) / 1000f * ln.fontSize }.getOrNull()
            if (w != null) {
                showText(cs, orig, newText, fit(ln.fontSize, w, avail), x, baselinePdf, fg)
                return
            }
        }

        // 2b) closest standard font (Latin text)
        val std = pickStandardFont(ln.fontName, ln.bold, ln.italic)
        val stdWidth = runCatching { std.getStringWidth(newText) / 1000f * ln.fontSize }.getOrNull()
        if (stdWidth != null) {
            showText(cs, std, newText, fit(ln.fontSize, stdWidth, avail), x, baselinePdf, fg)
            return
        }

        // 2c) any other script: shape with the system font, embed as a transparent image
        drawBitmapText(doc, cs, newText, ln, x, baselinePdf, avail, fg)
    }

    private fun fit(size: Float, width: Float, avail: Float): Float =
        if (width > avail) max(size * 0.6f, size * avail / width) else size

    private fun showText(cs: PDPageContentStream, font: PDFont, text: String, size: Float, x: Float, y: Float, fg: Int) {
        cs.beginText()
        cs.setFont(font, size)
        cs.setNonStrokingColor(Color.red(fg) / 255f, Color.green(fg) / 255f, Color.blue(fg) / 255f)
        cs.newLineAtOffset(x, y)
        cs.showText(text)
        cs.endText()
    }

    private fun drawBitmapText(
        doc: PDDocument,
        cs: PDPageContentStream,
        text: String,
        ln: TextLine,
        x: Float,
        baselinePdf: Float,
        avail: Float,
        fg: Int
    ) {
        val s = BITMAP_TEXT_SCALE
        val style = when {
            ln.bold && ln.italic -> Typeface.BOLD_ITALIC
            ln.bold -> Typeface.BOLD
            ln.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = ln.fontSize * s
            color = Color.argb(255, Color.red(fg), Color.green(fg), Color.blue(fg))
            typeface = Typeface.create(Typeface.DEFAULT, style)
        }
        var widthPx = paint.measureText(text)
        if (widthPx / s > avail) {
            paint.textSize = max(ln.fontSize * 0.6f, ln.fontSize * avail / (widthPx / s)) * s
            widthPx = paint.measureText(text)
        }
        val fm = paint.fontMetrics
        val ascent = -fm.ascent
        val descent = fm.descent
        val bmp = Bitmap.createBitmap(
            ceil(widthPx).toInt() + 4,
            ceil(ascent + descent).toInt() + 2,
            Bitmap.Config.ARGB_8888
        )
        Canvas(bmp).drawText(text, 2f, ascent + 1f, paint)
        val img = LosslessFactory.createFromImage(doc, bmp)
        cs.drawImage(img, x - 2f / s, baselinePdf - (descent + 1f) / s, bmp.width / s, bmp.height / s)
        bmp.recycle()
    }

    private fun pickStandardFont(name: String, bold: Boolean, italic: Boolean): PDType1Font {
        val n = name.lowercase()
        val serif = (n.contains("times") || n.contains("georgia") || n.contains("garamond") ||
                n.contains("cambria") || n.contains("minion") || n.contains("serif")) && !n.contains("sans")
        val mono = n.contains("courier") || n.contains("mono") || n.contains("consolas")
        return when {
            serif -> when {
                bold && italic -> PDType1Font.TIMES_BOLD_ITALIC
                bold -> PDType1Font.TIMES_BOLD
                italic -> PDType1Font.TIMES_ITALIC
                else -> PDType1Font.TIMES_ROMAN
            }
            mono -> when {
                bold && italic -> PDType1Font.COURIER_BOLD_OBLIQUE
                bold -> PDType1Font.COURIER_BOLD
                italic -> PDType1Font.COURIER_OBLIQUE
                else -> PDType1Font.COURIER
            }
            else -> when {
                bold && italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                bold -> PDType1Font.HELVETICA_BOLD
                italic -> PDType1Font.HELVETICA_OBLIQUE
                else -> PDType1Font.HELVETICA
            }
        }
    }
}
