package com.universalconverter.app.tools.privacy

import android.graphics.RectF
import com.universalconverter.app.tools.ocr.OcrLine
import kotlin.math.abs

object SensitiveFinder {

    private val groupOfFour = Regex("^\\d{4}$")
    private val spacedNumber = Regex("^(\\d{4})\\s?(\\d{4})\\s?(\\d{4})(\\s?(\\d{4}))?$")
    private val pan = Regex("^[A-Z]{5}\\d{4}[A-Z]$")

    private fun rect(i: OcrLine) = RectF(i.left.toFloat(), i.top.toFloat(), i.right.toFloat(), i.bottom.toFloat())

    private fun sameRow(a: OcrLine, b: OcrLine): Boolean {
        val h = (a.bottom - a.top).coerceAtLeast(1)
        return abs((a.top + a.bottom) / 2 - (b.top + b.bottom) / 2) < h * 0.7f
    }

    /** Fraction of the text width that covers the first [digits] digits. */
    private fun prefixFraction(text: String, digits: Int): Float {
        var count = 0
        for ((i, ch) in text.withIndex()) {
            if (ch.isDigit()) {
                count++
                if (count == digits) return (i + 1).toFloat() / text.length
            }
        }
        return 1f
    }

    /**
     * Aadhaar (12 digits) -> hides the first 8 digits, VID (16 digits) -> hides the first 12,
     * PAN -> hides the whole number. Works with word boxes or with whole-line boxes.
     */
    fun find(items: List<OcrLine>, aadhaar: Boolean, panCard: Boolean): List<RectF> {
        val out = ArrayList<RectF>()
        val used = BooleanArray(items.size)

        if (aadhaar) {
            for (i in items.indices) {
                if (used[i]) continue
                val t = items[i].text.trim()

                if (spacedNumber.matches(t)) {
                    val digits = t.count { it.isDigit() }
                    val r = rect(items[i])
                    r.right = r.left + (r.right - r.left) * prefixFraction(t, digits - 4)
                    out.add(r)
                    used[i] = true
                    continue
                }
                if (groupOfFour.matches(t)) {
                    val group = mutableListOf(i)
                    var j = i + 1
                    while (j < items.size && group.size < 4 && !used[j] &&
                        groupOfFour.matches(items[j].text.trim()) && sameRow(items[group.last()], items[j])
                    ) {
                        group.add(j)
                        j++
                    }
                    if (group.size >= 3) {
                        for (k in 0 until group.size - 1) out.add(rect(items[group[k]]))
                        group.forEach { used[it] = true }
                    }
                }
            }
        }
        if (panCard) {
            items.forEach { if (pan.matches(it.text.trim())) out.add(rect(it)) }
        }
        return out
    }
}
