package com.universalconverter.app.tools.image

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.universalconverter.app.core.util.Downloader
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline AI upscaling with Real-ESRGAN-General-x4v3 (BSD-3-Clause, about 5 MB) on ONNX Runtime.
 * The photo is cut into overlapping tiles, each tile is enhanced 4x, and the pieces are put back together.
 * The model is the ONNX export published by Qualcomm AI Hub (qualcomm/Real-ESRGAN-General-x4v3).
 */
object AiUpscaler {

    private const val MODEL_URL =
        "https://huggingface.co/qualcomm/Real-ESRGAN-General-x4v3/resolve/main/Real-ESRGAN-General-x4v3.onnx"

    private fun modelFile(context: Context) = File(File(context.filesDir, "ai").apply { mkdirs() }, "realesr_general_x4v3.onnx")

    fun isReady(context: Context) = modelFile(context).let { it.exists() && it.length() > 3_000_000L }

    fun download(context: Context): String? = Downloader.fetch(MODEL_URL, modelFile(context), 3_000_000L)

    /** Longest source side that keeps the result under about 16 million pixels. */
    fun fitSource(src: Bitmap, scale: Int): Bitmap {
        val maxPixels = 16_000_000.0
        val outPixels = src.width.toDouble() * src.height * scale * scale
        if (outPixels <= maxPixels) return src
        val k = sqrt(maxPixels / outPixels)
        return Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(16), (src.height * k).toInt().coerceAtLeast(16), true)
    }

    @Suppress("UNCHECKED_CAST")
    fun upscale(context: Context, source: Bitmap, scale: Int, onProgress: (Int, Int) -> Unit): Bitmap {
        val src = fitSource(source, scale)
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
        return env.createSession(modelFile(context).absolutePath, opts).use { session ->
            val inName = session.inputNames.iterator().next()
            val shape = (session.inputInfo[inName]!!.info as TensorInfo).shape
            val nchw = shape.size == 4 && shape[1] == 3L
            val tile = (if (nchw) shape[2] else shape[1]).let { if (it > 0) it.toInt() else 128 }
            val pad = 8
            val inner = tile - 2 * pad

            val w = src.width
            val h = src.height
            val srcPx = IntArray(w * h)
            src.getPixels(srcPx, 0, w, 0, 0, w, h)
            val out = Bitmap.createBitmap(w * scale, h * scale, Bitmap.Config.ARGB_8888)

            val tilesX = ceil(w / inner.toDouble()).toInt()
            val tilesY = ceil(h / inner.toDouble()).toInt()
            val total = tilesX * tilesY
            var done = 0
            val plane = tile * tile

            for (ty in 0 until tilesY) {
                for (tx in 0 until tilesX) {
                    val x0 = tx * inner
                    val y0 = ty * inner
                    val cw = min(inner, w - x0)
                    val ch = min(inner, h - y0)

                    val data = FloatArray(3 * plane)
                    for (yy in 0 until tile) {
                        val sy = (y0 - pad + yy).coerceIn(0, h - 1)
                        for (xx in 0 until tile) {
                            val sx = (x0 - pad + xx).coerceIn(0, w - 1)
                            val p = srcPx[sy * w + sx]
                            val r = Color.red(p) / 255f
                            val g = Color.green(p) / 255f
                            val b = Color.blue(p) / 255f
                            if (nchw) {
                                data[yy * tile + xx] = r
                                data[plane + yy * tile + xx] = g
                                data[2 * plane + yy * tile + xx] = b
                            } else {
                                val o = (yy * tile + xx) * 3
                                data[o] = r; data[o + 1] = g; data[o + 2] = b
                            }
                        }
                    }
                    val dims = if (nchw) longArrayOf(1, 3, tile.toLong(), tile.toLong()) else longArrayOf(1, tile.toLong(), tile.toLong(), 3)

                    val arr: Array<*> = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), dims).use { tensor ->
                        session.run(mapOf(inName to tensor)).use { res -> (res.get(0).value as Array<*>)[0] as Array<*> }
                    }
                    val outChw = arr.size == 3 && (arr[0] as Array<*>).size != 3
                    val oh = if (outChw) (arr[0] as Array<*>).size else arr.size
                    val fac = oh / tile

                    fun value(c: Int, y: Int, x: Int): Float =
                        if (outChw) ((arr[c] as Array<FloatArray>)[y])[x]
                        else ((arr[y] as Array<FloatArray>)[x])[c]

                    val tw = cw * fac
                    val th = ch * fac
                    val px = IntArray(tw * th)
                    for (yy in 0 until th) {
                        for (xx in 0 until tw) {
                            val oy = pad * fac + yy
                            val ox = pad * fac + xx
                            px[yy * tw + xx] = Color.rgb(
                                (value(0, oy, ox) * 255f).toInt().coerceIn(0, 255),
                                (value(1, oy, ox) * 255f).toInt().coerceIn(0, 255),
                                (value(2, oy, ox) * 255f).toInt().coerceIn(0, 255)
                            )
                        }
                    }
                    if (fac == scale) {
                        out.setPixels(px, 0, tw, x0 * scale, y0 * scale, tw, th)
                    } else {
                        val piece = Bitmap.createScaledBitmap(Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888), cw * scale, ch * scale, true)
                        val pp = IntArray(piece.width * piece.height)
                        piece.getPixels(pp, 0, piece.width, 0, 0, piece.width, piece.height)
                        out.setPixels(pp, 0, piece.width, x0 * scale, y0 * scale, piece.width, piece.height)
                    }
                    done++
                    onProgress(done, total)
                }
            }
            out
        }
    }
}
