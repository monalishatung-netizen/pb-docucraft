package com.universalconverter.app.tools.edit

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Offline, language-independent text helpers for PDFs (no AI model needed). */
object PdfInsight {

    /** Plain text of the whole PDF, one block per page. */
    fun plainText(loaded: PdfTextExtractor.Loaded): String =
        (0 until loaded.pageCount).joinToString("\n\n") { p ->
            rowsOf(loaded.lines[p].orEmpty()).joinToString(" ") { it.text }
        }.trim()

    /** Key-sentence extraction: sentences that contain the document's most frequent words rank first. */
    fun summarize(text: String, maxSentences: Int): String {
        val sentences = text.split(Regex("(?<=[.!?।॥])\\s+")).map { it.trim() }.filter { it.length >= 25 }
        if (sentences.size <= maxSentences) return sentences.joinToString("\n\n")

        val splitter = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        val words = sentences.map { s -> s.lowercase().split(splitter).filter { it.length >= 3 } }
        val freq = HashMap<String, Int>()
        words.forEach { ws -> ws.forEach { freq[it] = (freq[it] ?: 0) + 1 } }
        val total = freq.values.sum().coerceAtLeast(1)
        val common = freq.filter { it.value > total * 0.04 }.keys // very frequent words carry little meaning

        val scored = sentences.indices.map { i ->
            val unique = words[i].distinct().filter { it !in common }
            val score = if (unique.isEmpty()) 0.0 else unique.sumOf { (freq[it] ?: 0).toDouble() } / sqrt(unique.size.toDouble() + 3.0)
            i to score
        }
        val chosen = scored.sortedByDescending { it.second }.take(maxSentences).map { it.first }.sorted()
        return chosen.joinToString("\n\n") { sentences[it] }
    }

    private class Row(val text: String, val fontSize: Float, val bold: Boolean, val baseline: Float)

    private fun rowsOf(lines: List<TextLine>): List<Row> {
        val sorted = lines.sortedBy { it.baseline }
        val groups = ArrayList<MutableList<TextLine>>()
        for (l in sorted) {
            val g = groups.lastOrNull()
            if (g != null && abs(g.first().baseline - l.baseline) < max(g.first().fontSize, l.fontSize) * 0.45f) g.add(l)
            else groups.add(mutableListOf(l))
        }
        return groups.map { g ->
            g.sortBy { it.x }
            Row(g.joinToString("  ") { it.text.trim() }, g.first().fontSize, g.all { it.bold }, g.first().baseline)
        }
    }

    /** Headings from font size, bold text, bullet and numbered lists, paragraphs merged. */
    fun toMarkdown(loaded: PdfTextExtractor.Loaded): String {
        val sizes = loaded.lines.values.flatten().map { it.fontSize }.sorted()
        if (sizes.isEmpty()) return ""
        val base = sizes[sizes.size / 2]
        val bullet = Regex("^([•·▪◦\\-*]|\\d{1,2}[.)])\\s+")
        val out = StringBuilder()

        for (p in 0 until loaded.pageCount) {
            val rows = rowsOf(loaded.lines[p].orEmpty())
            var para = StringBuilder()
            var prev: Row? = null
            fun flush() {
                if (para.isNotEmpty()) {
                    out.append(para.toString().trim()).append("\n\n")
                    para = StringBuilder()
                }
            }
            for (r in rows) {
                val t = r.text
                val level = when {
                    r.fontSize >= base * 1.6f -> 1
                    r.fontSize >= base * 1.3f -> 2
                    r.fontSize >= base * 1.12f -> 3
                    else -> 0
                }
                if (level > 0) {
                    flush()
                    out.append("#".repeat(level)).append(' ').append(t).append("\n\n")
                    prev = null
                    continue
                }
                val b = bullet.find(t)
                if (b != null) {
                    flush()
                    out.append(if (b.value[0].isDigit()) t else "- " + t.substring(b.value.length)).append('\n')
                    prev = null
                    continue
                }
                val gap = if (prev != null) r.baseline - prev.baseline else 0f
                if (prev != null && gap > 0.01f && gap < prev.fontSize * 1.7f) para.append(' ') else flush()
                para.append(if (r.bold && t.length < 120) "**$t**" else t)
                prev = r
            }
            flush()
            if (p < loaded.pageCount - 1) out.append("---\n\n")
        }
        return out.toString().trim()
    }
}
