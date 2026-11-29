package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import android.graphics.Color

object SignatureProcessor {

    /**
     * crop* are fractions (0..1) trimmed from each side. Pixels brighter than [threshold]
     * become transparent; darker ones become soft, darkened ink. autoTrim then crops to the ink.
     */
    fun process(
        src: Bitmap,
        cropL: Float, cropT: Float, cropR: Float, cropB: Float,
        threshold: Int,
        autoTrim: Boolean
    ): Bitmap {
        val x0 = (src.width * cropL).toInt().coerceIn(0, src.width - 1)
        val y0 = (src.height * cropT).toInt().coerceIn(0, src.height - 1)
        val x1 = (src.width * (1f - cropR)).toInt().coerceIn(x0 + 1, src.width)
        val y1 = (src.height * (1f - cropB)).toInt().coerceIn(y0 + 1, src.height)
        val w = x1 - x0
        val h = y1 - y0

        val px = IntArray(w * h)
        src.getPixels(px, 0, w, x0, y0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        val t = threshold.coerceAtLeast(1).toFloat()

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val p = px[i]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val a = (((t - lum) / (t * 0.5f)).coerceIn(0f, 1f) * 255f).toInt()
                if (a > 0) {
                    px[i] = Color.argb(a, (r * 0.45f).toInt(), (g * 0.45f).toInt(), (b * 0.45f).toInt())
                    if (a > 40) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                } else {
                    px[i] = 0
                }
            }
        }

        val full = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        if (!autoTrim || maxX < minX || maxY < minY) return full

        val pad = 4
        val left = (minX - pad).coerceAtLeast(0)
        val top = (minY - pad).coerceAtLeast(0)
        val right = (maxX + pad).coerceAtMost(w - 1)
        val bottom = (maxY + pad).coerceAtMost(h - 1)
        return Bitmap.createBitmap(full, left, top, right - left + 1, bottom - top + 1)
    }
}
