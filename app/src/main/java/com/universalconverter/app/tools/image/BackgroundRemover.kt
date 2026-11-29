package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader

/**
 * 100% offline, no ML dependency. Estimates the background colour from the image border and
 * flood-fills inward from the edges. Works best for plain/studio backgrounds; the manual
 * brush covers the rest.
 */
object BackgroundRemover {

    fun autoRemove(src: Bitmap, tolerance: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        var sr = 0L
        var sg = 0L
        var sb = 0L
        var n = 0
        fun addBorder(p: Int) {
            sr += Color.red(p); sg += Color.green(p); sb += Color.blue(p); n++
        }
        for (x in 0 until w) { addBorder(px[x]); addBorder(px[(h - 1) * w + x]) }
        for (y in 0 until h) { addBorder(px[y * w]); addBorder(px[y * w + w - 1]) }
        val br = (sr / n).toInt()
        val bg = (sg / n).toInt()
        val bb = (sb / n).toInt()
        val tol2 = tolerance * tolerance

        fun isBackground(p: Int): Boolean {
            val dr = Color.red(p) - br
            val dg = Color.green(p) - bg
            val db = Color.blue(p) - bb
            return dr * dr + dg * dg + db * db <= tol2
        }

        val visited = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var sp = 0
        fun push(i: Int) {
            if (!visited[i] && isBackground(px[i])) {
                visited[i] = true
                stack[sp++] = i
            }
        }

        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }

        while (sp > 0) {
            val i = stack[--sp]
            val x = i % w
            val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }

        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            if (visited[i]) {
                out[i] = 0
            } else {
                val x = i % w
                val y = i / w
                val edge = (x > 0 && visited[i - 1]) || (x < w - 1 && visited[i + 1]) ||
                        (y > 0 && visited[i - w]) || (y < h - 1 && visited[i + w])
                out[i] = if (edge) (px[i] and 0x00FFFFFF) or (0xAA shl 24) else px[i]
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}

/** Manual touch-up: erase makes pixels transparent; restore copies them back from the original. */
object BrushEngine {
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    fun apply(original: Bitmap, target: Bitmap, x: Float, y: Float, radius: Float, erase: Boolean) {
        val canvas = Canvas(target)
        if (erase) {
            canvas.drawCircle(x, y, radius, erasePaint)
        } else {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(original, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
            }
            canvas.drawCircle(x, y, radius, paint)
        }
    }
}
