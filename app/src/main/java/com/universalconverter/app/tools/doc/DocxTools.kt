package com.universalconverter.app.tools.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.universalconverter.app.tools.edit.ColorSampler
import com.universalconverter.app.tools.edit.PdfTextExtractor
import com.universalconverter.app.tools.edit.TextLine
import com.universalconverter.app.tools.edit.TextRun
import com.universalconverter.app.tools.pdf.PdfEngine
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Geometry + text lines of one PDF page, in points. */
class PageLines(val width: Float, val height: Float, val lines: List<TextLine>)

/**
 * Free open-source PDF <-> Word pipeline, running on the device. Three PDF -> DOCX modes:
 *  - SAME LOOK (hybrid): the page (lines, tables, logos, photos, colours) is kept as a background
 *    picture with the text removed, and every text line is laid back on top as a real, editable
 *    Word text frame at the original position, size, style and colour.
 *  - FLOWING: text is rebuilt as normal Word paragraphs (reflows like a typed document).
 *  - EXACT: every page is one picture (identical, not editable).
 */
object DocxTools {

    const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    private const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    private const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val NS_PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"

    fun extractPageLines(context: Context, uri: Uri): List<PageLines> {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open PDF")
        return input.use { ins ->
            PDDocument.load(ins).use { doc ->
                val collected = PdfTextExtractor.collect(doc)
                (0 until doc.numberOfPages).map { i ->
                    val box = doc.getPage(i).cropBox
                    PageLines(box.width, box.height, collected[i].orEmpty().map { it.line })
                }
            }
        }
    }

    // ================================================================== SAME LOOK (hybrid)

    fun writeSameLookDocx(context: Context, uri: Uri, pages: List<PageLines>, out: OutputStream) {

        val k = 150f / 72f
        val jpgs = ArrayList<ByteArray>()
        val colors = ArrayList<List<String>>()

        pages.forEachIndexed { i, page ->
            val bmp = PdfEngine.renderPageBitmap(context, uri, i, k)
            val canvas = Canvas(bmp)
            val fill = Paint().apply { style = Paint.Style.FILL }
            val hexes = ArrayList<String>()
            for (ln in page.lines) {
                val l = max(0f, ln.x - 0.5f)
                val t = max(0f, ln.baseline - ln.fontSize * 0.85f)
                val r = min(page.width, ln.right + 0.5f)
                val b = min(page.height, ln.baseline + ln.fontSize * 0.22f)
                val (bg, fg) = ColorSampler.sample(bmp, k, l, t, r, b)
                fill.color = bg
                canvas.drawRect(l * k, t * k, r * k, b * k, fill)
                hexes.add(String.format("%06X", fg and 0xFFFFFF))
            }
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, bos)
            jpgs.add(bos.toByteArray())
            colors.add(hexes)
            bmp.recycle()
        }

        val body = StringBuilder()
        val rels = StringBuilder()
        pages.forEachIndexed { i, page ->
            val n = i + 1
            val cx = (page.width * 12700f).toLong()
            val cy = (page.height * 12700f).toLong()
            rels.append(imageRel(n))

            // background picture, anchored behind the text
            body.append("<w:p><w:pPr>")
            if (i > 0) body.append("<w:pageBreakBefore/>")
            body.append("<w:spacing w:before=\"0\" w:after=\"0\"/></w:pPr><w:r><w:drawing>")
            body.append("<wp:anchor distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\" simplePos=\"0\" relativeHeight=\"251658240\" behindDoc=\"1\" locked=\"0\" layoutInCell=\"1\" allowOverlap=\"1\">")
            body.append("<wp:simplePos x=\"0\" y=\"0\"/>")
            body.append("<wp:positionH relativeFrom=\"page\"><wp:posOffset>0</wp:posOffset></wp:positionH>")
            body.append("<wp:positionV relativeFrom=\"page\"><wp:posOffset>0</wp:posOffset></wp:positionV>")
            body.append("<wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/><wp:wrapNone/>")
            body.append("<wp:docPr id=\"$n\" name=\"Page background $n\"/><wp:cNvGraphicFramePr/>")
            body.append(graphicXml(n, cx, cy))
            body.append("</wp:anchor></w:drawing></w:r></w:p>")

            // every text line = a positioned, editable text frame
            page.lines.forEachIndexed { li, ln ->
                val fs = ln.fontSize
                val lineH = fs * 1.2f
                val xTw = (ln.x * 20f).roundToInt().coerceAtLeast(0)
                val yTw = ((ln.baseline - lineH * 0.8f) * 20f).roundToInt().coerceAtLeast(0)
                val wTw = (((ln.right - ln.x) * 1.15f + fs * 2f) * 20f).roundToInt()
                val hTw = (lineH * 20f).roundToInt()
                body.append("<w:p><w:pPr>")
                body.append("<w:framePr w:w=\"$wTw\" w:h=\"$hTw\" w:hRule=\"atLeast\" w:hSpace=\"0\" w:vSpace=\"0\" w:wrap=\"none\" w:vAnchor=\"page\" w:hAnchor=\"page\" w:x=\"$xTw\" w:y=\"$yTw\"/>")
                body.append("<w:spacing w:before=\"0\" w:after=\"0\" w:line=\"$hTw\" w:lineRule=\"exact\"/>")
                body.append("</w:pPr>")
                val hex = colors[i].getOrNull(li)
                ln.runs.forEach { body.append(runXml(it, hex)) }
                body.append("</w:p>")
            }
        }

        val p0 = pages.first()
        val pgW = (p0.width * 20f).roundToInt()
        val pgH = (p0.height * 20f).roundToInt()
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"$NS_W\" xmlns:r=\"$NS_R\" xmlns:wp=\"$NS_WP\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"$pgW\" w:h=\"$pgH\"/>" +
            "<w:pgMar w:top=\"0\" w:right=\"0\" w:bottom=\"0\" w:left=\"0\" w:header=\"0\" w:footer=\"0\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"

        writePackage(out, document, rels.toString(), jpgs)
    }

    // ================================================================== FLOWING

    private class FlowLine(
        val runs: List<TextRun>,
        val x: Float,
        val right: Float,
        val baseline: Float,
        val fontSize: Float,
        val bold: Boolean,
        val multi: Boolean
    )

    private class Para(val lines: MutableList<FlowLine>, val gapBefore: Float)

    private fun toFlowLines(lines: List<TextLine>): List<FlowLine> {
        val sorted = lines.sortedBy { it.baseline }
        val rows = ArrayList<MutableList<TextLine>>()
        for (ln in sorted) {
            val row = rows.lastOrNull()
            if (row != null && abs(row.first().baseline - ln.baseline) < max(row.first().fontSize, ln.fontSize) * 0.45f) {
                row.add(ln)
            } else {
                rows.add(mutableListOf(ln))
            }
        }
        return rows.map { row ->
            row.sortBy { it.x }
            val runs = ArrayList<TextRun>()
            row.forEachIndexed { i, ln ->
                if (i > 0) runs.add(TextRun("\t", false, false, ln.fontSize, ln.fontName))
                runs.addAll(ln.runs)
            }
            FlowLine(
                runs, row.first().x, row.maxOf { it.right },
                row.map { it.baseline }.average().toFloat(),
                row.first().fontSize, row.first().bold, row.size > 1
            )
        }
    }

    private fun buildParagraphs(flow: List<FlowLine>): List<Para> {
        val paras = ArrayList<Para>()
        var prevLine: FlowLine? = null
        for (ln in flow) {
            val last = paras.lastOrNull()
            val prev = last?.lines?.last()
            val gap = if (prev != null) ln.baseline - prev.baseline else 0f
            val merge = prev != null && !ln.multi && !prev.multi && gap > 0f && gap < prev.fontSize * 1.6f &&
                    abs(ln.fontSize - prev.fontSize) < 1.2f && ln.bold == prev.bold &&
                    abs(ln.x - prev.x) < prev.fontSize * 3f
            if (merge) {
                last!!.lines.add(ln)
            } else {
                val before = if (prevLine != null) max(0f, (ln.baseline - prevLine.baseline) - ln.fontSize * 1.25f) else 0f
                paras.add(Para(mutableListOf(ln), before))
            }
            prevLine = ln
        }
        return paras
    }

    fun writeFlowingDocx(pages: List<PageLines>, out: OutputStream) {
        val body = StringBuilder()
        pages.forEachIndexed { pageNo, page ->
            val paras = buildParagraphs(toFlowLines(page.lines))
            val minLeft = page.lines.minOfOrNull { it.x } ?: 0f
            var first = true
            for (p in paras) {
                val head = p.lines.first()
                val left = head.x
                val right = p.lines.maxOf { it.right }
                val center = (left + right) / 2f
                val align = when {
                    head.multi -> "left"
                    abs(center - page.width / 2f) < page.width * 0.03f && left > page.width * 0.12f -> "center"
                    (page.width - right) < page.width * 0.12f && left > page.width * 0.45f -> "right"
                    else -> "left"
                }
                val indent = if (align == "left") ((left - minLeft) * 20f).roundToInt().coerceIn(0, 6000) else 0
                val before = (p.gapBefore * 20f).roundToInt().coerceIn(0, 2400)

                body.append("<w:p><w:pPr>")
                if (first && pageNo > 0) body.append("<w:pageBreakBefore/>")
                body.append("<w:spacing w:before=\"$before\" w:after=\"0\"/>")
                if (indent > 0) body.append("<w:ind w:left=\"$indent\"/>")
                if (align != "left") body.append("<w:jc w:val=\"$align\"/>")
                body.append("</w:pPr>")
                p.lines.forEachIndexed { i, fl ->
                    if (i > 0) {
                        val r0 = fl.runs.first()
                        body.append(runXml(TextRun(" ", r0.bold, r0.italic, r0.fontSize, r0.fontName), null))
                    }
                    fl.runs.forEach { body.append(runXml(it, null)) }
                }
                body.append("</w:p>")
                first = false
            }
            if (paras.isEmpty() && pageNo > 0) body.append("<w:p><w:pPr><w:pageBreakBefore/></w:pPr></w:p>")
        }

        val p0 = pages.firstOrNull()
        val pgW = ((p0?.width ?: 595f) * 20f).roundToInt()
        val pgH = ((p0?.height ?: 842f) * 20f).roundToInt()
        val marginLeft = ((p0?.lines?.minOfOrNull { it.x } ?: 36f) * 20f).roundToInt().coerceIn(360, 2000)

        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"$NS_W\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"$pgW\" w:h=\"$pgH\"/>" +
            "<w:pgMar w:top=\"720\" w:right=\"720\" w:bottom=\"720\" w:left=\"$marginLeft\" " +
            "w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"

        writePackage(out, document, "", emptyList())
    }

    // ================================================================== EXACT (images only)

    fun writeExactDocx(context: Context, uri: Uri, out: OutputStream) {
        val pageCount = PdfEngine.pageCount(context, uri)
        val k = 150f / 72f
        val images = ArrayList<ByteArray>()
        val sizes = ArrayList<Pair<Float, Float>>()
        for (i in 0 until pageCount) {
            val bmp = PdfEngine.renderPageBitmap(context, uri, i, k)
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos)
            images.add(bos.toByteArray())
            sizes.add((bmp.width / k) to (bmp.height / k))
            bmp.recycle()
        }

        val body = StringBuilder()
        val rels = StringBuilder()
        images.indices.forEach { i ->
            val n = i + 1
            val (wPt, hPt) = sizes[i]
            val cx = (wPt * 0.975f * 12700f).toLong()
            val cy = (hPt * 0.975f * 12700f).toLong()
            rels.append(imageRel(n))
            body.append("<w:p><w:pPr>")
            if (i > 0) body.append("<w:pageBreakBefore/>")
            body.append("<w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr><w:r><w:drawing>")
            body.append("<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
            body.append("<wp:extent cx=\"$cx\" cy=\"$cy\"/>")
            body.append("<wp:docPr id=\"$n\" name=\"Page $n\"/>")
            body.append("<wp:cNvGraphicFramePr><a:graphicFrameLocks xmlns:a=\"$NS_A\" noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>")
            body.append(graphicXml(n, cx, cy))
            body.append("</wp:inline></w:drawing></w:r></w:p>")
        }

        val pgW = ((sizes.firstOrNull()?.first ?: 595f) * 20f).roundToInt()
        val pgH = ((sizes.firstOrNull()?.second ?: 842f) * 20f).roundToInt()
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"$NS_W\" xmlns:r=\"$NS_R\" xmlns:wp=\"$NS_WP\"><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"$pgW\" w:h=\"$pgH\"/>" +
            "<w:pgMar w:top=\"0\" w:right=\"0\" w:bottom=\"0\" w:left=\"0\" w:header=\"0\" w:footer=\"0\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"

        writePackage(out, document, rels.toString(), images)
    }

    // ================================================================== DOCX -> text

    fun readDocxText(context: Context, uri: Uri): String {
        val xml: ByteArray = context.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins).use { zip ->
                var entry = zip.nextEntry
                var data: ByteArray? = null
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        data = zip.readBytes()
                        break
                    }
                    entry = zip.nextEntry
                }
                data
            }
        } ?: throw IOException("This is not a valid .docx file")

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")

        val sb = StringBuilder()
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "t" -> inText = true
                    "tab" -> sb.append('\t')
                    "br", "cr" -> sb.append('\n')
                }
                XmlPullParser.TEXT -> if (inText) sb.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "p" -> sb.append('\n')
                }
            }
            event = parser.next()
        }
        return sb.toString().trim()
    }

    // ================================================================== shared XML helpers

    private fun family(name: String): String {
        val n = name.lowercase()
        return when {
            (n.contains("times") || n.contains("georgia") || n.contains("garamond") ||
                    n.contains("cambria") || n.contains("minion") || n.contains("serif")) && !n.contains("sans") -> "Times New Roman"
            n.contains("courier") || n.contains("mono") || n.contains("consolas") -> "Courier New"
            else -> "Arial"
        }
    }

    private fun runXml(r: TextRun, colorHex: String?): String {
        val sz = (r.fontSize * 2f).roundToInt().coerceIn(8, 144)
        val font = family(r.fontName)
        val sb = StringBuilder("<w:r><w:rPr><w:rFonts w:ascii=\"$font\" w:hAnsi=\"$font\" w:cs=\"Nirmala UI\"/>")
        if (r.bold) sb.append("<w:b/>")
        if (r.italic) sb.append("<w:i/>")
        if (colorHex != null) sb.append("<w:color w:val=\"$colorHex\"/>")
        sb.append("<w:sz w:val=\"$sz\"/><w:szCs w:val=\"$sz\"/></w:rPr>")
        r.text.split("\t").forEachIndexed { i, part ->
            if (i > 0) sb.append("<w:tab/>")
            if (part.isNotEmpty()) {
                sb.append("<w:t xml:space=\"preserve\">").append(escapeXml(part)).append("</w:t>")
            }
        }
        sb.append("</w:r>")
        return sb.toString()
    }

    private fun imageRel(n: Int): String =
        "<Relationship Id=\"rIdImg$n\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/page$n.jpg\"/>"

    private fun graphicXml(n: Int, cx: Long, cy: Long): String =
        "<a:graphic xmlns:a=\"$NS_A\"><a:graphicData uri=\"$NS_PIC\">" +
            "<pic:pic xmlns:pic=\"$NS_PIC\">" +
            "<pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"page$n.jpg\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdImg$n\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>" +
            "</pic:pic></a:graphicData></a:graphic>"

    private fun writePackage(out: OutputStream, document: String, imageRels: String, images: List<ByteArray>) {
        val zip = ZipOutputStream(out)
        put(zip, "[Content_Types].xml", contentTypes(images.isNotEmpty()))
        put(zip, "_rels/.rels", rootRels())
        put(zip, "word/document.xml", document)
        if (images.isNotEmpty()) {
            put(
                zip, "word/_rels/document.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">$imageRels</Relationships>"
            )
            images.forEachIndexed { i, bytes ->
                zip.putNextEntry(ZipEntry("word/media/page${i + 1}.jpg"))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        zip.finish()
    }

    private fun put(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun contentTypes(withJpeg: Boolean): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            (if (withJpeg) "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" else "") +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "</Types>"

    private fun rootRels(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "</Relationships>"

    private fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
