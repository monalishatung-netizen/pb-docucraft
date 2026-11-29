package com.universalconverter.app.tools.edit

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max

object ColorSampler {

    /**
     * Samples (background, ink) colours for a box. l/t/r/b are in the same units as the bitmap
     * divided by [k] (use k = 1f for pixel coordinates, k = render scale for PDF points).
     * Background = median of a thin ring just outside the box; ink = average of the pixels
     * furthest from the background inside the box.
     */
    fun sample(shot: Bitmap, k: Float, l: Float, t: Float, r: Float, b: Float): Pair<Int, Int> {
        val x0 = (l * k).toInt().coerceIn(0, shot.width - 1)
        val y0 = (t * k).toInt().coerceIn(0, shot.height - 1)
        val x1 = (r * k).toInt().coerceIn(x0 + 1, shot.width)
        val y1 = (b * k).toInt().coerceIn(y0 + 1, shot.height)

        fun px(x: Int, y: Int): Int? =
            if (x in 0 until shot.width && y in 0 until shot.height) shot.getPixel(x, y) else null

        val ring = 3
        val rs = ArrayList<Int>()
        val gs = ArrayList<Int>()
        val bs = ArrayList<Int>()
        fun addPx(p: Int?) {
            if (p == null) return
            rs.add(Color.red(p)); gs.add(Color.green(p)); bs.add(Color.blue(p))
        }
        for (x in (x0 - ring) until (x1 + ring)) {
            for (d in 1..ring) {
                addPx(px(x, y0 - d))
                addPx(px(x, y1 - 1 + d))
            }
        }
        for (y in y0 until y1) {
            for (d in 1..ring) {
                addPx(px(x0 - d, y))
                addPx(px(x1 - 1 + d, y))
            }
        }
        val bg = if (rs.isEmpty()) Color.WHITE else {
            rs.sort(); gs.sort(); bs.sort()
            Color.rgb(rs[rs.size / 2], gs[gs.size / 2], bs[bs.size / 2])
        }

        class P(val d: Int, val c: Int)
        val far = ArrayList<P>()
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val p = shot.getPixel(x, y)
                val dr = Color.red(p) - Color.red(bg)
                val dg = Color.green(p) - Color.green(bg)
                val db = Color.blue(p) - Color.blue(bg)
                val d = dr * dr + dg * dg + db * db
                if (d > 40 * 40) far.add(P(d, p))
            }
        }
        val fg = if (far.isEmpty()) {
            val lum = 0.299f * Color.red(bg) + 0.587f * Color.green(bg) + 0.114f * Color.blue(bg)
            if (lum > 128f) Color.BLACK else Color.WHITE
        } else {
            far.sortByDescending { it.d }
            val take = max(1, far.size / 10)
            var rr = 0; var gg = 0; var bb = 0
            for (i in 0 until take) {
                rr += Color.red(far[i].c); gg += Color.green(far[i].c); bb += Color.blue(far[i].c)
            }
            Color.rgb(rr / take, gg / take, bb / take)
        }
        return bg to fg
    }
}
