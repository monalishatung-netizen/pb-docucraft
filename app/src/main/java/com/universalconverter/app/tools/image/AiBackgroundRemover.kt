package com.universalconverter.app.tools.image

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Offline AI background removal with U²-Net-small (u2netp, Apache-2.0, about 5 MB) running on
 * ONNX Runtime Mobile (MIT). The model file is downloaded once on first use and then kept offline.
 */
object AiBackgroundRemover {

    private const val MODEL_URL = "https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2netp.onnx"
    private const val SIZE = 320

    private fun modelFile(context: Context) = File(File(context.filesDir, "ai").apply { mkdirs() }, "u2netp.onnx")

    fun isReady(context: Context): Boolean = modelFile(context).let { it.exists() && it.length() > 1_000_000L }

    /** Blocking. Returns null on success, or an error message. */
    fun download(context: Context): String? {
        val target = modelFile(context)
        val tmp = File(target.parentFile, "u2netp.onnx.part")
        return try {
            val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) {
                "model download failed (HTTP ${conn.responseCode})"
            } else {
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (tmp.length() > 1_000_000L && tmp.renameTo(target)) null else "model file looks incomplete"
            }
        } catch (e: Exception) {
            tmp.delete()
            "model download failed: ${e.message}"
        }
    }

    /** Blocking and CPU heavy: call from a background dispatcher. Returns an ARGB bitmap with cut-out alpha. */
    @Suppress("UNCHECKED_CAST")
    fun removeBackground(context: Context, src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height

        // ---- pre-process: 320x320, scale by max, ImageNet normalisation, CHW
        val small = Bitmap.createScaledBitmap(src, SIZE, SIZE, true)
        val px = IntArray(SIZE * SIZE)
        small.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        var maxV = 1f
        for (p in px) maxV = max(maxV, max(Color.red(p), max(Color.green(p), Color.blue(p))).toFloat())
        val plane = SIZE * SIZE
        val data = FloatArray(3 * plane)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in 0 until plane) {
            val p = px[i]
            data[i] = (Color.red(p) / maxV - mean[0]) / std[0]
            data[plane + i] = (Color.green(p) / maxV - mean[1]) / std[1]
            data[2 * plane + i] = (Color.blue(p) / maxV - mean[2]) / std[2]
        }

        // ---- inference
        val env = OrtEnvironment.getEnvironment()
        val mask: Array<FloatArray> = env.createSession(modelFile(context).absolutePath, OrtSession.SessionOptions()).use { session ->
            val inputName = session.inputNames.iterator().next()
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val out = result.get(0).value as Array<Array<Array<FloatArray>>>
                    out[0][0]
                }
            }
        }

        // ---- post-process: min-max normalise, build a 320x320 alpha map, scale to the photo size
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (row in mask) for (v in row) {
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        val range = max(1e-6f, hi - lo)
        val alphaPx = IntArray(plane)
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                val a = (((mask[y][x] - lo) / range) * 255f).toInt().coerceIn(0, 255)
                alphaPx[y * SIZE + x] = Color.argb(255, a, a, a)
            }
        }
        val alphaSmall = Bitmap.createBitmap(alphaPx, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val alphaFull = Bitmap.createScaledBitmap(alphaSmall, w, h, true)

        val srcPx = IntArray(w * h)
        src.getPixels(srcPx, 0, w, 0, 0, w, h)
        val maskPx = IntArray(w * h)
        alphaFull.getPixels(maskPx, 0, w, 0, 0, w, h)
        for (i in 0 until w * h) {
            val a = Color.red(maskPx[i])
            srcPx[i] = (srcPx[i] and 0x00FFFFFF) or (a shl 24)
        }
        return Bitmap.createBitmap(srcPx, w, h, Bitmap.Config.ARGB_8888)
    }
}
