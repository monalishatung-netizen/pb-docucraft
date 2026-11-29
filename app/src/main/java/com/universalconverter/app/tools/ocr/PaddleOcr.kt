package com.universalconverter.app.tools.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import com.universalconverter.app.core.util.Downloader
import org.json.JSONArray
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PaddleModel(val label: String, val dir: String) {
    LATIN("English / Latin (≈78 MB)", "ppocrv6"),
    DEVANAGARI("Hindi / Devanagari (≈12 MB)", "devanagari")
}

/**
 * PaddleOCR (Apache-2.0) text detection + recognition running on ONNX Runtime Mobile.
 * Models are the ONNX exports published in the "mxaln/docscanner-ocr" repository; they are
 * downloaded once and then work offline. Detection is the DB algorithm (axis-aligned boxes),
 * recognition is CTC greedy decoding.
 */
object PaddleOcr {

    private const val BASE = "https://huggingface.co/mxaln/docscanner-ocr/resolve/main/"

    private fun dir(context: Context) = File(context.filesDir, "paddle").apply { mkdirs() }
    private fun detFile(context: Context) = File(dir(context), "det_model.onnx")
    private fun recFile(context: Context, m: PaddleModel) = File(dir(context), "${m.dir}_rec_model.onnx")
    private fun charFile(context: Context, m: PaddleModel) = File(dir(context), "${m.dir}_charset.json")

    fun isReady(context: Context, m: PaddleModel): Boolean =
        detFile(context).exists() && recFile(context, m).exists() && charFile(context, m).exists()

    /** Blocking. Returns null on success or an error message. */
    fun download(context: Context, m: PaddleModel): String? {
        if (!detFile(context).exists()) {
            Downloader.fetch("${BASE}detector/det_model.onnx", detFile(context), 1_000_000L)?.let { return it }
        }
        if (!charFile(context, m).exists()) {
            Downloader.fetch("${BASE}${m.dir}/charset.json", charFile(context, m), 500L)?.let { return it }
        }
        if (!recFile(context, m).exists()) {
            Downloader.fetch("${BASE}${m.dir}/rec_model.onnx", recFile(context, m), 1_000_000L)?.let { return it }
        }
        return null
    }

    fun recognize(context: Context, bitmap: Bitmap, model: PaddleModel): List<OcrLine> {
        val charset = JSONArray(charFile(context, model).readText()).let { arr ->
            List(arr.length()) { arr.getString(it) }
        }
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()
        return env.createSession(detFile(context).absolutePath, opts).use { det ->
            env.createSession(recFile(context, model).absolutePath, OrtSession.SessionOptions()).use { rec ->
                val boxes = ordered(detect(env, det, bitmap))
                val out = ArrayList<OcrLine>()
                for (b in boxes) {
                    val (text, score) = recognizeCrop(env, rec, bitmap, b, charset)
                    if (text.isNotBlank() && score > 0.3f) {
                        out.add(OcrLine(text, b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
                    }
                }
                out
            }
        }
    }

    // ------------------------------------------------------------------ detection (DB)

    @Suppress("UNCHECKED_CAST")
    private fun firstPlane(v: Any?): Array<FloatArray> {
        var cur: Any? = v
        while (cur is Array<*>) {
            val first = cur[0]
            if (first is FloatArray) return cur as Array<FloatArray>
            cur = first
        }
        throw IllegalStateException("unexpected model output shape")
    }

    private fun detect(env: OrtEnvironment, session: OrtSession, bmp: Bitmap): List<RectF> {
        val w0 = bmp.width
        val h0 = bmp.height
        val longSide = max(w0, h0)
        val scale = if (longSide > 960) 960f / longSide else 1f
        val w = max(32, (w0 * scale / 32f).roundToInt() * 32)
        val h = max(32, (h0 * scale / 32f).roundToInt() * 32)

        val resized = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        resized.getPixels(px, 0, w, 0, 0, w, h)
        val plane = w * h
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = px[i]
            // BGR channel order; PaddleOCR applies the ImageNet mean/std in that order
            data[i] = (Color.blue(p) / 255f - 0.485f) / 0.229f
            data[plane + i] = (Color.green(p) / 255f - 0.456f) / 0.224f
            data[2 * plane + i] = (Color.red(p) / 255f - 0.406f) / 0.225f
        }

        val inputName = session.inputNames.iterator().next()
        val prob: Array<FloatArray> = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(data), longArrayOf(1, 3, h.toLong(), w.toLong())
        ).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result -> firstPlane(result.get(0).value) }
        }

        val ph = prob.size
        val pw = prob[0].size
        val visited = BooleanArray(ph * pw)
        val stack = IntArray(ph * pw)
        val sx = w0.toFloat() / pw
        val sy = h0.toFloat() / ph
        val boxes = ArrayList<RectF>()

        for (start in 0 until ph * pw) {
            if (visited[start]) continue
            val sxp = start % pw
            val syp = start / pw
            if (prob[syp][sxp] <= 0.3f) continue

            var sp = 0
            stack[sp++] = start
            visited[start] = true
            var minX = sxp; var maxX = sxp; var minY = syp; var maxY = syp
            var sum = 0f
            var count = 0
            while (sp > 0) {
                val i = stack[--sp]
                val x = i % pw
                val y = i / pw
                sum += prob[y][x]
                count++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0 && !visited[i - 1] && prob[y][x - 1] > 0.3f) { visited[i - 1] = true; stack[sp++] = i - 1 }
                if (x < pw - 1 && !visited[i + 1] && prob[y][x + 1] > 0.3f) { visited[i + 1] = true; stack[sp++] = i + 1 }
                if (y > 0 && !visited[i - pw] && prob[y - 1][x] > 0.3f) { visited[i - pw] = true; stack[sp++] = i - pw }
                if (y < ph - 1 && !visited[i + pw] && prob[y + 1][x] > 0.3f) { visited[i + pw] = true; stack[sp++] = i + pw }
            }
            val bw = (maxX - minX + 1).toFloat()
            val bh = (maxY - minY + 1).toFloat()
            if (count < 12 || min(bw, bh) < 3f || sum / count < 0.5f) continue

            // DB "unclip": grow the shrunk text kernel back to the real text region
            val d = 1.5f * bw * bh / (2f * (bw + bh))
            val l = max(0f, (minX - d) * sx)
            val t = max(0f, (minY - d) * sy)
            val r = min(w0.toFloat(), (maxX + 1 + d) * sx)
            val b = min(h0.toFloat(), (maxY + 1 + d) * sy)
            if (r - l > 4f && b - t > 4f) boxes.add(RectF(l, t, r, b))
        }
        return boxes
    }

    /** Reading order: rows top to bottom, left to right inside a row. */
    private fun ordered(boxes: List<RectF>): List<RectF> {
        val sorted = boxes.sortedBy { it.top }
        val rows = ArrayList<MutableList<RectF>>()
        for (b in sorted) {
            val row = rows.lastOrNull()
            if (row != null && abs(row.first().centerY() - b.centerY()) < 0.5f * min(row.first().height(), b.height())) row.add(b)
            else rows.add(mutableListOf(b))
        }
        return rows.flatMap { r -> r.sortedBy { it.left } }
    }

    // ------------------------------------------------------------------ recognition (CTC)

    private fun recognizeCrop(
        env: OrtEnvironment,
        session: OrtSession,
        bmp: Bitmap,
        box: RectF,
        charset: List<String>
    ): Pair<String, Float> {
        val l = floor(box.left).toInt().coerceIn(0, bmp.width - 1)
        val t = floor(box.top).toInt().coerceIn(0, bmp.height - 1)
        val r = ceil(box.right).toInt().coerceIn(l + 1, bmp.width)
        val b = ceil(box.bottom).toInt().coerceIn(t + 1, bmp.height)
        val crop = Bitmap.createBitmap(bmp, l, t, r - l, b - t)

        val targetH = 48
        val targetW = ceil(targetH * crop.width.toFloat() / crop.height).toInt().coerceIn(16, 1600)
        val scaled = Bitmap.createScaledBitmap(crop, targetW, targetH, true)
        val px = IntArray(targetW * targetH)
        scaled.getPixels(px, 0, targetW, 0, 0, targetW, targetH)
        val plane = targetW * targetH
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = px[i]
            data[i] = (Color.blue(p) / 255f - 0.5f) / 0.5f
            data[plane + i] = (Color.green(p) / 255f - 0.5f) / 0.5f
            data[2 * plane + i] = (Color.red(p) / 255f - 0.5f) / 0.5f
        }

        val inputName = session.inputNames.iterator().next()
        val steps: Array<FloatArray> = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(data), longArrayOf(1, 3, targetH.toLong(), targetW.toLong())
        ).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result -> firstPlane(result.get(0).value) }
        }

        val sb = StringBuilder()
        var prev = 0
        var scoreSum = 0f
        var scoreCount = 0
        for (step in steps) {
            var best = 0
            var bestV = -Float.MAX_VALUE
            for (c in step.indices) if (step[c] > bestV) { bestV = step[c]; best = c }
            if (best != 0 && best != prev) {
                when {
                    best in 1..charset.size -> sb.append(charset[best - 1])
                    best == charset.size + 1 -> sb.append(' ')
                }
                scoreSum += bestV
                scoreCount++
            }
            prev = best
        }
        return sb.toString().trim() to (if (scoreCount == 0) 0f else scoreSum / scoreCount)
    }
}
