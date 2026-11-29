package com.universalconverter.app.tools.image

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/** Classical (non-AI) clean-up for photos of documents: shadow removal, sharpening, 2x upscale. */
object PhotoEnhancer {

    fun enhance(src: Bitmap, removeShadow: Boolean, sharpen: Float, upscale2x: Boolean): Bitmap {
        var bmp = src
        if (removeShadow) bmp = removeShadows(bmp)
        if (upscale2x) bmp = Bitmap.createScaledBitmap(bmp, bmp.width * 2, bmp.height * 2, true)
        if (sharpen > 0.01f) bmp = sharpen(bmp, sharpen)
        return bmp
    }

    private fun lum(p: Int) = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)

    private fun removeShadows(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val sw = max(4, w / 16)
        val sh = max(4, h / 16)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val sp = IntArray(sw * sh)
        small.getPixels(sp, 0, sw, 0, 0, sw, sh)
        val l = FloatArray(sw * sh) { lum(sp[it]) }

        // max filter: the paper colour is the brightest thing nearby, text and creases are darker
        val dil = FloatArray(sw * sh)
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                var m = 0f
                for (dy in -2..2) for (dx in -2..2) {
                    val yy = (y + dy).coerceIn(0, sh - 1)
                    val xx = (x + dx).coerceIn(0, sw - 1)
                    m = max(m, l[yy * sw + xx])
                }
                dil[y * sw + x] = m
            }
        }
        val mapPx = IntArray(sw * sh) {
            val v = dil[it].toInt().coerceIn(0, 255)
            Color.rgb(v, v, v)
        }
        val map = Bitmap.createScaledBitmap(Bitmap.createBitmap(mapPx, sw, sh, Bitmap.Config.ARGB_8888), w, h, true)

        val px = IntArray(w * h)
        val mp = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        map.getPixels(mp, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val bg = max(40f, Color.red(mp[i]).toFloat())
            val f = min(4f, 238f / bg)
            val p = px[i]
            px[i] = Color.rgb(
                min(255, (Color.red(p) * f).toInt()),
                min(255, (Color.green(p) * f).toInt()),
                min(255, (Color.blue(p) * f).toInt())
            )
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Unsharp mask with a 3x3 box blur. */
    private fun sharpen(src: Bitmap, amount: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val out = px.copyOf()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                var sr = 0; var sg = 0; var sb = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val p = px[(y + dy) * w + (x + dx)]
                    sr += Color.red(p); sg += Color.green(p); sb += Color.blue(p)
                }
                val c = px[y * w + x]
                val r = Color.red(c) + amount * (Color.red(c) - sr / 9f)
                val g = Color.green(c) + amount * (Color.green(c) - sg / 9f)
                val b = Color.blue(c) + amount * (Color.blue(c) - sb / 9f)
                out[y * w + x] = Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
