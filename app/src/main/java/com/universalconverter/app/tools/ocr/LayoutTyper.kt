package com.universalconverter.app.tools.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.universalconverter.app.tools.edit.ColorSampler
import kotlin.math.max
import kotlin.math.min

/**
 * "Handwritten -> typed, same layout": every recognised handwriting line is wiped with the paper's
 * own background colour and the (corrected) text is typed back at exactly that spot.
 */
object LayoutTyper {

    fun render(src: Bitmap, lines: List<OcrLine>, texts: List<String>, serif: Boolean): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val fill = Paint().apply { style = Paint.Style.FILL }

        lines.forEachIndexed { i, ln ->
            val text = texts.getOrElse(i) { ln.text }
            val h = (ln.bottom - ln.top).toFloat()
            val pad = max(2f, h * 0.12f)
            val l = max(0f, ln.left - pad)
            val t = max(0f, ln.top - pad)
            val r = min(out.width.toFloat(), ln.right + pad)
            val b = min(out.height.toFloat(), ln.bottom + pad)

            val (bg, _) = ColorSampler.sample(out, 1f, l, t, r, b)
            fill.color = bg
            canvas.drawRect(l, t, r, b, fill)
            if (text.isBlank()) return@forEachIndexed

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = Color.BLACK
                typeface = if (serif) Typeface.SERIF else Typeface.SANS_SERIF
                textSize = h * 0.72f
            }
            val avail = max(10f, (ln.right - ln.left) * 1.08f)
            val w = paint.measureText(text)
            if (w > avail) paint.textSize = paint.textSize * avail / w
            canvas.drawText(text, ln.left.toFloat(), ln.bottom - h * 0.22f, paint)
        }
        return out
    }
}
