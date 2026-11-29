package com.universalconverter.app.tools.edit

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A piece of a line that has one uniform style. */
class TextRun(
    val text: String,
    val bold: Boolean,
    val italic: Boolean,
    val fontSize: Float,
    val fontName: String
)

/**
 * One visual text segment (words on one row that sit close together).
 * Wide gaps (table cells, columns) start a new segment.
 * All coordinates are in PDF points, origin = top-left of the page.
 */
class TextLine(
    val page: Int,
    val index: Int,
    val text: String,
    val x: Float,
    val right: Float,
    val baseline: Float,
    val fontSize: Float,
    val fontName: String,
    val bold: Boolean,
    val italic: Boolean,
    val pageWidth: Float,
    val pageHeight: Float,
    val runs: List<TextRun>
) {
    val top: Float get() = baseline - fontSize * 0.95f
    val bottom: Float get() = baseline + fontSize * 0.28f
}

/** A line plus the PDFont object (valid only while its PDDocument is open). */
class LineInfo(val line: TextLine, val font: PDFont?)

private class Word(
    val text: String,
    val x: Float,
    val right: Float,
    val baseline: Float,
    val fontSize: Float,
    val fontName: String,
    val bold: Boolean,
    val italic: Boolean,
    val font: PDFont?
)

/** PDFBox calls writeString once per WORD, so words are regrouped into segments afterwards. */
private class WordCollector : PDFTextStripper() {
    val pages = LinkedHashMap<Int, MutableList<Word>>()
    val sizes = HashMap<Int, Pair<Float, Float>>()

    init {
        setSortByPosition(true)
    }

    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
        if (textPositions.isEmpty() || text.isBlank()) return
        val pageIdx = getCurrentPageNo() - 1
        val page = document.getPage(pageIdx)
        if (page.rotation != 0) return // rotated pages are not supported

        val box = page.cropBox
        sizes.getOrPut(pageIdx) { box.width to box.height }

        val first = textPositions.first()
        val last = textPositions.last()
        val sizeList = textPositions.map { it.fontSizeInPt }.sorted()
        val fontName = first.font?.name.orEmpty()
        val lower = fontName.lowercase()
        pages.getOrPut(pageIdx) { mutableListOf() }.add(
            Word(
                text = text.trim(),
                x = first.x,
                right = last.x + last.widthDirAdj,
                baseline = textPositions.map { it.y }.average().toFloat(),
                fontSize = sizeList[sizeList.size / 2],
                fontName = fontName,
                bold = lower.contains("bold") || lower.contains("black") || lower.contains("heavy"),
                italic = lower.contains("italic") || lower.contains("oblique"),
                font = first.font
            )
        )
    }
}

object PdfTextExtractor {

    fun collect(doc: PDDocument): Map<Int, List<LineInfo>> {
        val collector = WordCollector()
        collector.getText(doc)
        val result = LinkedHashMap<Int, List<LineInfo>>()
        for ((pageIdx, words) in collector.pages) {
            val (pw, ph) = collector.sizes[pageIdx] ?: continue
            result[pageIdx] = segment(pageIdx, words, pw, ph)
        }
        return result
    }

    private fun segment(pageIdx: Int, words: List<Word>, pw: Float, ph: Float): List<LineInfo> {
        // 1) rows by baseline
        val sorted = words.sortedBy { it.baseline }
        val rows = ArrayList<MutableList<Word>>()
        for (w in sorted) {
            val row = rows.lastOrNull()
            if (row != null && abs(row.first().baseline - w.baseline) < max(row.first().fontSize, w.fontSize) * 0.45f) {
                row.add(w)
            } else {
                rows.add(mutableListOf(w))
            }
        }
        // 2) segments inside a row (wide gap = new segment)
        val segments = ArrayList<List<Word>>()
        for (row in rows) {
            row.sortBy { it.x }
            var cur = ArrayList<Word>()
            for (w in row) {
                val prev = cur.lastOrNull()
                if (prev != null && w.x - prev.right > max(prev.fontSize, w.fontSize) * 2.0f) {
                    segments.add(cur)
                    cur = ArrayList()
                }
                cur.add(w)
            }
            if (cur.isNotEmpty()) segments.add(cur)
        }
        // 3) build lines with styled runs
        return segments.mapIndexed { index, seg -> build(pageIdx, index, seg, pw, ph) }
    }

    private fun build(pageIdx: Int, index: Int, seg: List<Word>, pw: Float, ph: Float): LineInfo {
        val runs = ArrayList<TextRun>()
        val sb = StringBuilder()
        var cur: Word? = null
        var curKey: String? = null
        fun pushRun() {
            val c = cur ?: return
            runs.add(TextRun(sb.toString(), c.bold, c.italic, c.fontSize, c.fontName))
            sb.setLength(0)
        }
        for (w in seg) {
            val key = "${w.bold}|${w.italic}|${w.fontSize.roundToInt()}"
            if (cur != null && key == curKey) {
                sb.append(' ').append(w.text)
            } else {
                if (cur != null) {
                    sb.append(' ')
                    pushRun()
                }
                cur = w
                curKey = key
                sb.append(w.text)
            }
        }
        pushRun()

        val dominant = runs.maxByOrNull { it.text.length } ?: runs.first()
        val line = TextLine(
            page = pageIdx,
            index = index,
            text = runs.joinToString("") { it.text },
            x = seg.first().x,
            right = seg.last().right,
            baseline = seg.map { it.baseline }.average().toFloat(),
            fontSize = dominant.fontSize,
            fontName = dominant.fontName,
            bold = dominant.bold,
            italic = dominant.italic,
            pageWidth = pw,
            pageHeight = ph,
            runs = runs
        )
        return LineInfo(line, seg.first().font)
    }

    class Loaded(val pageCount: Int, val lines: Map<Int, List<TextLine>>)

    fun load(context: Context, uri: Uri): Loaded {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open PDF")
        return input.use { ins ->
            PDDocument.load(ins).use { doc ->
                val map = collect(doc).mapValues { (_, v) -> v.map { it.line } }
                Loaded(doc.numberOfPages, map)
            }
        }
    }
}
