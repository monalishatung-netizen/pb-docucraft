package com.universalconverter.app.tools.table

import com.universalconverter.app.tools.ocr.OcrLine
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max

/** Turns OCR boxes into a rows × columns grid by clustering vertical and horizontal positions. */
object TableBuilder {

    private class Cell(var text: String, var left: Int, var right: Int)

    fun build(items: List<OcrLine>): List<List<String>> {
        if (items.isEmpty()) return emptyList()
        val heights = items.map { it.bottom - it.top }.sorted()
        val medH = max(8, heights[heights.size / 2])

        // 1) rows
        val sorted = items.sortedBy { (it.top + it.bottom) / 2 }
        val rows = ArrayList<MutableList<OcrLine>>()
        for (it in sorted) {
            val cy = (it.top + it.bottom) / 2f
            val row = rows.lastOrNull()
            if (row != null && abs(row.map { (it.top + it.bottom) / 2f }.average().toFloat() - cy) < medH * 0.6f) row.add(it)
            else rows.add(mutableListOf(it))
        }

        // 2) cells: neighbouring words of a row that are close together belong to one cell
        val rowCells = rows.map { row ->
            val cells = ArrayList<Cell>()
            for (w in row.sortedBy { it.left }) {
                val last = cells.lastOrNull()
                if (last != null && w.left - last.right < medH * 1.1f) {
                    last.text += " " + w.text
                    last.right = max(last.right, w.right)
                } else {
                    cells.add(Cell(w.text, w.left, w.right))
                }
            }
            cells
        }

        // 3) columns: cluster the left edges of all cells
        val lefts = rowCells.flatten().map { it.left }.sorted()
        val anchors = ArrayList<Int>()
        for (x in lefts) {
            if (anchors.isEmpty() || x - anchors.last() > medH * 2f) anchors.add(x)
            else anchors[anchors.lastIndex] = (anchors.last() + x) / 2
        }

        // 4) grid
        return rowCells.map { cells ->
            val line = Array(anchors.size) { "" }
            for (c in cells) {
                var best = 0
                var bestD = Int.MAX_VALUE
                anchors.forEachIndexed { i, a -> val d = abs(c.left - a); if (d < bestD) { bestD = d; best = i } }
                line[best] = if (line[best].isEmpty()) c.text else line[best] + " " + c.text
            }
            line.toList()
        }
    }

    fun toTsv(grid: List<List<String>>): String = grid.joinToString("\n") { it.joinToString("\t") }

    fun fromTsv(text: String): List<List<String>> =
        text.split("\n").filter { it.isNotEmpty() }.map { it.split("\t") }
}

object XlsxWriter {

    private fun colName(i: Int): String {
        var n = i
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }

    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .filter { it.code >= 0x20 || it == '\t' || it == '\n' }

    private val numeric = Regex("^-?\\d{1,15}(\\.\\d+)?$")

    fun write(grid: List<List<String>>, out: OutputStream) {
        val sheet = StringBuilder()
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sheet.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        grid.forEachIndexed { r, row ->
            sheet.append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, v ->
                if (v.isNotEmpty()) {
                    val ref = colName(c) + (r + 1)
                    if (numeric.matches(v.trim())) {
                        sheet.append("<c r=\"$ref\"><v>${v.trim()}</v></c>")
                    } else {
                        sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>")
                    }
                }
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")

        val zip = ZipOutputStream(out)
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>")
        put("_rels/.rels",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
        put("xl/workbook.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
                "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>")
        put("xl/_rels/workbook.xml.rels",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>")
        put("xl/worksheets/sheet1.xml", sheet.toString())
        zip.finish()
    }

    fun toCsv(grid: List<List<String>>): String = grid.joinToString("\r\n") { row ->
        row.joinToString(",") { v -> if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v }
    }
}
