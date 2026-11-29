package com.universalconverter.app.tools.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.universalconverter.app.core.util.FileUtils
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

enum class PdfQuality(val label: String, val scale: Float, val jpeg: Float) {
    LIGHT("Smaller file", 1.0f, 0.6f),
    STANDARD("Standard", 1.5f, 0.8f),
    HIGH("High quality", 2.2f, 0.92f)
}

enum class A4Mode(val label: String) {
    CARD_SIZE("ID card size (85.6 × 54 mm)"),
    FIT_HALF("Fit half page each")
}

/** pages == null means all pages. Indices are zero-based. */
class PdfPart(val uri: Uri, val pages: List<Int>? = null)

class CompressResult(val bytes: ByteArray, val level: Int, val reachedTarget: Boolean)

object PdfEngine {

    // ------------------------------------------------------------------ basics

    private inline fun <T> withRenderer(context: Context, uri: Uri, block: (PdfRenderer) -> T): T {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Cannot open PDF")
        return pfd.use { fd -> PdfRenderer(fd).use { renderer -> block(renderer) } }
    }

    fun pageCount(context: Context, uri: Uri): Int =
        withRenderer(context, uri) { it.pageCount }

    private fun renderPage(page: PdfRenderer.Page, scale: Float): Bitmap {
        val bmp = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bmp
    }

    fun renderPageBitmap(context: Context, uri: Uri, index: Int, scale: Float): Bitmap =
        withRenderer(context, uri) { r -> r.openPage(index).use { renderPage(it, scale) } }

    fun renderPageFromFile(file: java.io.File, index: Int, scale: Float): Bitmap {
        val pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        return pfd.use { fd -> PdfRenderer(fd).use { r -> r.openPage(index).use { renderPage(it, scale) } } }
    }

    /** "1-3,5,8-10" -> zero-based indices in the order typed. Reverse ranges like 5-2 are allowed. */
    fun parsePageRanges(input: String, pageCount: Int): Result<List<Int>> = runCatching {
        val result = LinkedHashSet<Int>()
        input.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { token ->
            if (token.contains("-")) {
                val parts = token.split("-")
                require(parts.size == 2) { "Invalid range: $token" }
                val a = parts[0].trim().toInt()
                val b = parts[1].trim().toInt()
                require(a in 1..pageCount && b in 1..pageCount) { "Page out of range: $token (1–$pageCount)" }
                val range = if (a <= b) a..b else a downTo b
                range.forEach { result.add(it - 1) }
            } else {
                val p = token.toInt()
                require(p in 1..pageCount) { "Page out of range: $p (1–$pageCount)" }
                result.add(p - 1)
            }
        }
        require(result.isNotEmpty()) { "Enter at least one page" }
        result.toList()
    }

    /** Image file -> bitmap, PDF file -> its first page rendered at print quality. */
    fun loadImageOrFirstPdfPage(context: Context, uri: Uri): Bitmap? {
        val type = context.contentResolver.getType(uri).orEmpty()
        return if (type == "application/pdf") {
            runCatching { renderPageBitmap(context, uri, 0, 2.5f) }.getOrNull()
        } else {
            FileUtils.loadBitmap(context, uri, 2400)
        }
    }

    // ------------------------------------------------------------------ merge / split

    /**
     * Vector merge (keeps text, links and small size) using PDFBox. If a file is encrypted or
     * unsupported, falls back to an image-based merge at the chosen quality.
     */
    fun merge(context: Context, uris: List<Uri>, quality: PdfQuality, out: OutputStream) {
        val bytes = try {
            mergeVector(context, uris)
        } catch (e: Exception) {
            rasterBytes(context, uris.map { PdfPart(it) }, quality)
        }
        out.write(bytes)
    }

    private fun mergeVector(context: Context, uris: List<Uri>): ByteArray {
        PDFBoxResourceLoader.init(context.applicationContext)
        val streams = uris.map { context.contentResolver.openInputStream(it) ?: throw IOException("Cannot open PDF") }
        val bos = ByteArrayOutputStream()
        try {
            val merger = PDFMergerUtility()
            streams.forEach { merger.addSource(it) }
            merger.destinationStream = bos
            merger.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
        } finally {
            streams.forEach { runCatching { it.close() } }
        }
        return bos.toByteArray()
    }

    /** Extract selected pages (zero-based, in the given order). Vector first, image fallback. */
    fun split(context: Context, uri: Uri, pages: List<Int>, quality: PdfQuality, out: OutputStream) {
        val bytes = try {
            splitVector(context, uri, pages)
        } catch (e: Exception) {
            rasterBytes(context, listOf(PdfPart(uri, pages)), quality)
        }
        out.write(bytes)
    }

    private fun splitVector(context: Context, uri: Uri, pages: List<Int>): ByteArray {
        PDFBoxResourceLoader.init(context.applicationContext)
        val bos = ByteArrayOutputStream()
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open PDF")
        input.use { ins ->
            val src = PDDocument.load(ins)
            try {
                val dst = PDDocument()
                try {
                    pages.forEach { dst.importPage(src.getPage(it)) }
                    dst.save(bos)
                } finally {
                    dst.close()
                }
            } finally {
                src.close()
            }
        }
        return bos.toByteArray()
    }

    private fun rasterBytes(context: Context, parts: List<PdfPart>, quality: PdfQuality): ByteArray {
        val bos = ByteArrayOutputStream()
        JpegPdfWriter(context, quality.jpeg).use { writer ->
            for (part in parts) {
                withRenderer(context, part.uri) { renderer ->
                    val indices = part.pages ?: (0 until renderer.pageCount).toList()
                    for (i in indices) {
                        renderer.openPage(i).use { page ->
                            val bmp = renderPage(page, quality.scale)
                            writer.addPage(bmp, page.width.toFloat(), page.height.toFloat())
                            bmp.recycle()
                        }
                    }
                }
            }
            writer.save(bos)
        }
        return bos.toByteArray()
    }

    // ------------------------------------------------------------------ compress / resize

    private val ladder = listOf(
        1.6f to 0.85f,
        1.4f to 0.72f,
        1.2f to 0.60f,
        1.0f to 0.50f,
        0.85f to 0.40f,
        0.70f to 0.30f
    )
    val levelCount: Int get() = ladder.size

    /**
     * Re-renders pages and embeds them as JPEG. Starts at [startLevel] (0 = gentle ... 5 = strongest)
     * and, when [targetBytes] is given, steps up until the result fits or the strongest level is reached.
     */
    fun compress(
        context: Context,
        uri: Uri,
        startLevel: Int,
        targetBytes: Long?,
        fitA4: Boolean
    ): CompressResult {
        var level = startLevel.coerceIn(0, ladder.lastIndex)
        while (true) {
            val (scale, q) = ladder[level]
            val bytes = renderCompressed(context, uri, scale, q, fitA4)
            val reached = targetBytes == null || bytes.size <= targetBytes
            if (reached || level == ladder.lastIndex) return CompressResult(bytes, level, reached)
            level++
        }
    }

    private fun renderCompressed(context: Context, uri: Uri, scale: Float, quality: Float, fitA4: Boolean): ByteArray {
        val bos = ByteArrayOutputStream()
        JpegPdfWriter(context, quality).use { writer ->
            withRenderer(context, uri) { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val bmp = renderPage(page, scale)
                        var wPt = page.width.toFloat()
                        var hPt = page.height.toFloat()
                        if (fitA4) {
                            if (wPt <= hPt) { wPt = 595f; hPt = 842f } else { wPt = 842f; hPt = 595f }
                        }
                        writer.addPage(bmp, wPt, hPt)
                        bmp.recycle()
                    }
                }
            }
            writer.save(bos)
        }
        return bos.toByteArray()
    }

    // ------------------------------------------------------------------ A4 sheet

    fun buildA4Sheet(
        context: Context,
        images: List<Bitmap>,
        out: OutputStream,
        mode: A4Mode,
        cardScale: Float,
        guides: Boolean
    ) {
        val pageW = 595f
        val pageH = 842f
        val density = 300f / 72f // render the sheet at 300 dpi
        val sheet = Bitmap.createBitmap((pageW * density).toInt(), (pageH * density).toInt(), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)
            canvas.scale(density, density)

            val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val guidePaint = Paint().apply {
                style = Paint.Style.STROKE
                color = Color.LTGRAY
                strokeWidth = 0.6f
                pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            }

            val boxW: Float
            val boxH: Float
            val gap: Float
            if (mode == A4Mode.CARD_SIZE) {
                boxW = 85.6f / 25.4f * 72f * cardScale
                boxH = 54f / 25.4f * 72f * cardScale
                gap = 30f
            } else {
                val margin = 36f
                boxW = pageW - 2 * margin
                boxH = (pageH - 3 * margin) / 2f
                gap = margin
            }

            val count = images.size
            val totalH = count * boxH + (count - 1) * gap
            var top = if (mode == A4Mode.CARD_SIZE) maxOf(36f, (pageH - totalH) / 2f) else 36f
            val left = (pageW - boxW) / 2f

            images.forEach { bmp ->
                val s = minOf(boxW / bmp.width, boxH / bmp.height)
                val w = bmp.width * s
                val h = bmp.height * s
                val dx = left + (boxW - w) / 2f
                val dy = top + (boxH - h) / 2f
                canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + w, dy + h), bitmapPaint)
                if (guides) canvas.drawRect(left, top, left + boxW, top + boxH, guidePaint)
                top += boxH + gap
            }

            JpegPdfWriter(context, 0.92f).use { writer ->
                writer.addPage(sheet, pageW, pageH)
                writer.save(out)
            }
        } finally {
            sheet.recycle()
        }
    }
}
