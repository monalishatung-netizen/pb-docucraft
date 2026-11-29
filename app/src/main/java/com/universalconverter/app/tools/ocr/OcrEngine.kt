package com.universalconverter.app.tools.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import com.universalconverter.app.core.util.Downloader
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OcrLanguage(val label: String, val spec: String)

/** One recognised piece of text (line or word) with its box in image pixels. */
class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Tesseract (open-source, Apache 2.0) with the more accurate tessdata_best packs, downloaded once;
 * and Google ML Kit text recognition (free, on-device, Latin script).
 */
object OcrEngine {

    val languages = listOf(
        OcrLanguage("English", "eng"),
        OcrLanguage("Bangla + English", "ben+eng"),
        OcrLanguage("Hindi + English", "hin+eng")
    )

    private const val BASE_URL = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/main/"

    private fun root(context: Context) = File(context.filesDir, "ocr")
    private fun tessData(context: Context) = File(root(context), "tessdata").apply { mkdirs() }

    fun missingPacks(context: Context, spec: String): List<String> =
        spec.split("+").filter { !File(tessData(context), "$it.traineddata").exists() }

    /** Blocking. Returns null on success or an error message. */
    fun downloadPack(context: Context, code: String): String? =
        Downloader.fetch("$BASE_URL$code.traineddata", File(tessData(context), "$code.traineddata"), 500_000L)

    /** Plain text. Blocking and CPU heavy. */
    fun recognize(context: Context, bitmap: Bitmap, spec: String): String {
        val api = TessBaseAPI()
        try {
            if (!api.init(root(context).absolutePath, spec)) {
                throw IllegalStateException("OCR engine could not start (missing language data?)")
            }
            api.setImage(OcrPreprocess.prepare(bitmap))
            return api.getUTF8Text().orEmpty().trim()
        } finally {
            api.recycle()
        }
    }

    fun recognizeLines(context: Context, bitmap: Bitmap, spec: String): List<OcrLine> =
        tessBoxes(context, bitmap, spec, TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)

    fun recognizeWords(context: Context, bitmap: Bitmap, spec: String): List<OcrLine> =
        tessBoxes(context, bitmap, spec, TessBaseAPI.PageIteratorLevel.RIL_WORD)

    private fun tessBoxes(context: Context, bitmap: Bitmap, spec: String, level: Int): List<OcrLine> {
        val api = TessBaseAPI()
        try {
            if (!api.init(root(context).absolutePath, spec)) {
                throw IllegalStateException("OCR engine could not start (missing language data?)")
            }
            api.setImage(OcrPreprocess.prepare(bitmap))
            api.getUTF8Text() // runs the recognition
            val iterator = api.getResultIterator() ?: return emptyList()
            val out = ArrayList<OcrLine>()
            try {
                iterator.begin()
                do {
                    val t = iterator.getUTF8Text(level)?.trim().orEmpty()
                    val r = iterator.getBoundingRect(level)
                    if (t.isNotEmpty() && r != null) out.add(OcrLine(t, r.left, r.top, r.right, r.bottom))
                } while (iterator.next(level))
            } finally {
                iterator.delete()
            }
            return out
        } finally {
            api.recycle()
        }
    }

    suspend fun recognizeLinesMlKit(bitmap: Bitmap): List<OcrLine> = mlKit(bitmap, words = false)

    suspend fun recognizeWordsMlKit(bitmap: Bitmap): List<OcrLine> = mlKit(bitmap, words = true)

    private suspend fun mlKit(bitmap: Bitmap, words: Boolean): List<OcrLine> = suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { it.lines }
                val out = if (words) {
                    lines.flatMap { it.elements }.mapNotNull { e ->
                        val r = e.boundingBox ?: return@mapNotNull null
                        OcrLine(e.text.trim(), r.left, r.top, r.right, r.bottom)
                    }
                } else {
                    lines.mapNotNull { l ->
                        val r = l.boundingBox ?: return@mapNotNull null
                        OcrLine(l.text.trim(), r.left, r.top, r.right, r.bottom)
                    }
                }.filter { it.text.isNotEmpty() }
                recognizer.close()
                cont.resume(out)
            }
            .addOnFailureListener { e ->
                recognizer.close()
                cont.resumeWithException(e)
            }
    }
}
