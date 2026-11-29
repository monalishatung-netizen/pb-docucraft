package com.universalconverter.app.tools.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    COLOR_BOOST("Color boost"),
    GRAYSCALE("Grayscale"),
    BLACK_WHITE("Black & white")
}

/**
 * Pure-Kotlin document scanner (no OpenCV, fully offline).
 * Corner order everywhere: top-left, top-right, bottom-right, bottom-left.
 */
object DocumentScanner {

    fun defaultCorners(w: Int, h: Int): List<PointF> {
        val mx = w * 0.06f
        val my = h * 0.06f
        return listOf(
            PointF(mx, my), PointF(w - mx, my), PointF(w - mx, h - my), PointF(mx, h - my)
        )
    }

    /**
     * Finds the largest bright blob (paper on a darker surface) with Otsu thresholding and takes its
     * four extreme points. Falls back to an inset rectangle when no convincing paper is found.
     * The user can always fine-tune the corners by dragging.
     */
    fun detectCorners(src: Bitmap): List<PointF> {
        val k = min(1f, 360f / max(src.width, src.height))
        val w = max(8, (src.width * k).toInt())
        val h = max(8, (src.height * k).toInt())
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        val gray = IntArray(w * h) {
            val p = px[it]
            ((0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p))).toInt()
        }

        val t = otsu(gray)
        val labels = IntArray(w * h)
        val stack = IntArray(w * h)
        var bestLabel = 0
        var bestSize = 0
        var label = 0

        for (start in 0 until w * h) {
            if (labels[start] != 0 || gray[start] <= t) continue
            label++
            var sp = 0
            var size = 0
            stack[sp++] = start
            labels[start] = label
            while (sp > 0) {
                val i = stack[--sp]
                size++
                val x = i % w
                val y = i / w
                if (x > 0 && labels[i - 1] == 0 && gray[i - 1] > t) { labels[i - 1] = label; stack[sp++] = i - 1 }
                if (x < w - 1 && labels[i + 1] == 0 && gray[i + 1] > t) { labels[i + 1] = label; stack[sp++] = i + 1 }
                if (y > 0 && labels[i - w] == 0 && gray[i - w] > t) { labels[i - w] = label; stack[sp++] = i - w }
                if (y < h - 1 && labels[i + w] == 0 && gray[i + w] > t) { labels[i + w] = label; stack[sp++] = i + w }
            }
            if (size > bestSize) {
                bestSize = size
                bestLabel = label
            }
        }

        val ratio = bestSize.toFloat() / (w * h)
        if (bestLabel == 0 || ratio < 0.15f || ratio > 0.97f) return defaultCorners(src.width, src.height)

        var tl = Int.MAX_VALUE; var br = Int.MIN_VALUE
        var tr = Int.MIN_VALUE; var bl = Int.MAX_VALUE
        var pTL = PointF(0f, 0f); var pBR = PointF(w.toFloat(), h.toFloat())
        var pTR = PointF(w.toFloat(), 0f); var pBL = PointF(0f, h.toFloat())
        for (i in 0 until w * h) {
            if (labels[i] != bestLabel) continue
            val x = i % w
            val y = i / w
            val s = x + y
            val d = x - y
            if (s < tl) { tl = s; pTL = PointF(x.toFloat(), y.toFloat()) }
            if (s > br) { br = s; pBR = PointF(x.toFloat(), y.toFloat()) }
            if (d > tr) { tr = d; pTR = PointF(x.toFloat(), y.toFloat()) }
            if (d < bl) { bl = d; pBL = PointF(x.toFloat(), y.toFloat()) }
        }
        val inv = 1f / k
        return listOf(pTL, pTR, pBR, pBL).map { PointF(it.x * inv, it.y * inv) }
    }

    private fun otsu(gray: IntArray): Int {
        val hist = IntArray(256)
        for (g in gray) hist[g.coerceIn(0, 255)]++
        val total = gray.size
        var sum = 0L
        for (i in 0 until 256) sum += i.toLong() * hist[i]
        var sumB = 0L
        var wB = 0
        var maxVar = -1.0
        var threshold = 128
        for (i in 0 until 256) {
            wB += hist[i]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += i.toLong() * hist[i]
            val mB = sumB.toDouble() / wB
            val mF = (sum - sumB).toDouble() / wF
            val v = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (v > maxVar) {
                maxVar = v
                threshold = i
            }
        }
        return threshold
    }

    /** Perspective-corrects the quad into a flat rectangle (max 2200 px on the long side). */
    fun warp(src: Bitmap, c: List<PointF>): Bitmap {
        fun dist(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y)
        var outW = max(dist(c[0], c[1]), dist(c[3], c[2]))
        var outH = max(dist(c[0], c[3]), dist(c[1], c[2]))
        val k = min(1f, 2200f / max(outW, outH))
        outW = max(16f, outW * k)
        outH = max(16f, outH * k)

        val srcPts = floatArrayOf(
            c[0].x, c[0].y, c[1].x, c[1].y, c[2].x, c[2].y, c[3].x, c[3].y
        )
        val dstPts = floatArrayOf(0f, 0f, outW, 0f, outW, outH, 0f, outH)
        val m = Matrix()
        m.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        val out = Bitmap.createBitmap(outW.toInt(), outH.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap = when (filter) {
        ScanFilter.ORIGINAL -> src
        ScanFilter.COLOR_BOOST -> colorMatrix(src, saturation = 1.15f, contrast = 1.35f, brightness = -35f)
        ScanFilter.GRAYSCALE -> colorMatrix(src, saturation = 0f, contrast = 1.45f, brightness = -45f)
        ScanFilter.BLACK_WHITE -> adaptiveBlackWhite(src)
    }

    private fun colorMatrix(src: Bitmap, saturation: Float, contrast: Float, brightness: Float): Bitmap {
        val sat = ColorMatrix().apply { setSaturation(saturation) }
        val con = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        sat.postConcat(con)
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(sat) }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /** Local-mean (integral image) thresholding: crisp text, white paper, no shadows. */
    private fun adaptiveBlackWhite(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h) {
            val p = px[it]
            (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)).toInt()
        }

        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 1..h) {
            var rowSum = 0L
            for (x in 1..w) {
                rowSum += gray[(y - 1) * w + (x - 1)]
                integral[y * stride + x] = integral[(y - 1) * stride + x] + rowSum
            }
        }

        val r = max(8, max(w, h) / 40)
        for (y in 0 until h) {
            val y0 = max(0, y - r)
            val y1 = min(h - 1, y + r)
            for (x in 0 until w) {
                val x0 = max(0, x - r)
                val x1 = min(w - 1, x + r)
                val area = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[(y1 + 1) * stride + (x1 + 1)] - integral[y0 * stride + (x1 + 1)] -
                        integral[(y1 + 1) * stride + x0] + integral[y0 * stride + x0]
                val mean = sum.toFloat() / area
                px[y * w + x] = if (gray[y * w + x] < mean * 0.92f) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
