package com.universalconverter.app.tools.doc

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

/** Lays plain text out on A4 pages with real (selectable, Unicode-capable) text. */
object TextPdfWriter {

    fun write(text: String, out: OutputStream, fontSizePt: Float = 12f) {
        val pageW = 595
        val pageH = 842
        val margin = 56
        val width = pageW - 2 * margin
        val maxH = pageH - 2 * margin

        val content = if (text.isEmpty()) " " else text
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSizePt
            color = Color.BLACK
        }
        val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, width)
            .setLineSpacing(2f, 1f)
            .build()

        val doc = PdfDocument()
        try {
            var line = 0
            var pageNo = 1
            while (true) {
                val startTop = layout.getLineTop(line)
                var end = line
                while (end + 1 < layout.lineCount && layout.getLineBottom(end + 1) - startTop <= maxH) end++

                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
                val canvas = page.canvas
                canvas.save()
                canvas.translate(margin.toFloat(), margin - startTop.toFloat())
                canvas.clipRect(0f, startTop.toFloat(), width.toFloat(), layout.getLineBottom(end).toFloat())
                layout.draw(canvas)
                canvas.restore()
                doc.finishPage(page)

                line = end + 1
                pageNo++
                if (line >= layout.lineCount) break
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }
}
