package com.universalconverter.app.tools.ocr

import android.graphics.Bitmap
import android.graphics.Color

object OcrPreprocess {
    /** Grayscale + automatic levels (2%..98%). Keeps the image size, so boxes stay valid. */
    fun prepare(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        val hist = IntArray(256)
        for (i in px.indices) {
            val p = px[i]
            val g = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)).toInt().coerceIn(0, 255)
            gray[i] = g
            hist[g]++
        }
        val total = w * h
        var acc = 0
        var lo = 0
        while (lo < 255 && acc + hist[lo] < total * 0.02) { acc += hist[lo]; lo++ }
        acc = 0
        var hi = 255
        while (hi > 0 && acc + hist[hi] < total * 0.02) { acc += hist[hi]; hi-- }
        if (hi - lo < 20) return src
        val range = (hi - lo).toFloat()
        for (i in px.indices) {
            val v = ((gray[i] - lo) * 255f / range).toInt().coerceIn(0, 255)
            px[i] = Color.rgb(v, v, v)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
