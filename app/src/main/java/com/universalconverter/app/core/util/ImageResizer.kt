package com.universalconverter.app.core.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.ByteArrayOutputStream

class EncodeResult(
    val bytes: ByteArray,
    val quality: Int,
    val reachedTarget: Boolean,
    val width: Int,
    val height: Int
)

object ImageResizer {

    fun flattenOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    /**
     * Resizes to exactly width x height (null = keep), then encodes.
     * For lossy formats, binary-searches the highest quality that stays under targetBytes.
     * Dimensions are never changed to hit the size; if the target is unreachable,
     * the smallest possible output is returned with reachedTarget = false.
     */
    fun encode(
        src: Bitmap,
        width: Int?,
        height: Int?,
        format: OutFormat,
        targetBytes: Long?
    ): EncodeResult {
        val w = (width ?: src.width).coerceAtLeast(1)
        val h = (height ?: src.height).coerceAtLeast(1)

        var work = if (w == src.width && h == src.height) src
        else Bitmap.createScaledBitmap(src, w, h, true)
        if (format == OutFormat.JPG && work.hasAlpha()) work = flattenOnWhite(work)

        fun compress(q: Int): ByteArray {
            val bos = ByteArrayOutputStream()
            work.compress(format.compressFormat(), q, bos)
            return bos.toByteArray()
        }

        if (targetBytes == null || !format.lossy) {
            val bytes = compress(100)
            return EncodeResult(bytes, 100, targetBytes == null || bytes.size <= targetBytes, w, h)
        }

        var lo = 1
        var hi = 100
        var best: ByteArray? = null
        var bestQ = 1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val data = compress(mid)
            if (data.size <= targetBytes) {
                best = data
                bestQ = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (best != null) EncodeResult(best, bestQ, true, w, h)
        else EncodeResult(compress(1), 1, false, w, h)
    }
}
