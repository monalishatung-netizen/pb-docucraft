package com.universalconverter.app.tools.pdf

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import com.universalconverter.app.tools.ocr.OcrLine
import java.io.File
import java.io.OutputStream

/**
 * Builds a PDF where every page is a JPEG image (real DCT compression, so files stay small).
 * The bitmap is fitted (aspect preserved) and centred on a page of the given size in PDF points.
 */
class JpegPdfWriter(context: Context, private val jpegQuality: Float) : AutoCloseable {

    private val doc: PDDocument

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
        doc = PDDocument()
    }

    fun addPage(bmp: Bitmap, pageWidthPt: Float, pageHeightPt: Float) {
        val page = PDPage(PDRectangle(pageWidthPt, pageHeightPt))
        doc.addPage(page)
        if (bmp.hasAlpha()) bmp.setHasAlpha(false)
        val image = JPEGFactory.createFromImage(doc, bmp, jpegQuality)
        val s = minOf(pageWidthPt / bmp.width, pageHeightPt / bmp.height)
        val w = bmp.width * s
        val h = bmp.height * s
        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(image, (pageWidthPt - w) / 2f, (pageHeightPt - h) / 2f, w, h)
        }
    }

    private val fontCache = HashMap<String, PDFont?>()

    private fun fontFor(text: String): PDFont? {
        val key = when {
            text.any { it.code in 0x0980..0x09FF } -> "bn"
            text.any { it.code in 0x0900..0x097F } -> "hi"
            else -> "latin"
        }
        return fontCache.getOrPut(key) {
            when (key) {
                "bn" -> loadSystemFont("/system/fonts/NotoSansBengali-Regular.ttf")
                "hi" -> loadSystemFont("/system/fonts/NotoSansDevanagari-Regular.ttf")
                else -> PDType1Font.HELVETICA
            }
        }
    }

    private fun loadSystemFont(path: String): PDFont? {
        val f = File(path)
        return if (f.exists()) runCatching { PDType0Font.load(doc, f) }.getOrNull() else null
    }

    /**
     * A page that is the scanned picture plus an invisible text layer made from the OCR result,
     * so the PDF looks identical but its text can be searched and copied.
     */
    fun addPageWithText(bmp: Bitmap, pageWidthPt: Float, pageHeightPt: Float, lines: List<OcrLine>) {
        val page = PDPage(PDRectangle(pageWidthPt, pageHeightPt))
        doc.addPage(page)
        if (bmp.hasAlpha()) bmp.setHasAlpha(false)
        val image = JPEGFactory.createFromImage(doc, bmp, jpegQuality)
        val kx = pageWidthPt / bmp.width
        val ky = pageHeightPt / bmp.height
        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(image, 0f, 0f, pageWidthPt, pageHeightPt)
            cs.beginText()
            cs.setRenderingMode(RenderingMode.NEITHER)
            for (ln in lines) {
                val font = fontFor(ln.text) ?: continue
                if (runCatching { font.getStringWidth(ln.text) }.isFailure) continue
                val size = maxOf(4f, (ln.bottom - ln.top) * ky * 0.8f)
                cs.setFont(font, size)
                val x = ln.left * kx
                val y = pageHeightPt - ln.bottom * ky + (ln.bottom - ln.top) * ky * 0.2f
                cs.setTextMatrix(Matrix.getTranslateInstance(x, y))
                cs.showText(ln.text)
            }
            cs.endText()
        }
    }

    fun save(out: OutputStream) {
        doc.save(out)
    }

    override fun close() {
        doc.close()
    }
}
