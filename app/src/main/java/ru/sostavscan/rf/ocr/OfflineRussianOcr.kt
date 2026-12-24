package ru.sostavscan.rf.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
import kotlin.math.max
import java.io.File

/** Word-level geometry returned in the coordinate space of the input bitmap. */
data class RussianOcrWord(
    val text: String,
    val bounds: Rect,
    val confidence: Float = 100f
)

data class RussianOcrResult(
    val text: String,
    val words: List<RussianOcrWord>,
    val reliableText: String = text,
    val meanConfidence: Int = 0
)

/** On-device Russian/Cyrillic OCR. The traineddata file is bundled into the APK at build time. */
class OfflineRussianOcr(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val tessDataDir = File(appContext.filesDir, "tesseract")
    private val api = TessBaseAPI()
    private var initialized = false

    @Synchronized
    fun recognize(bitmap: Bitmap): String = recognizeDetailed(bitmap).text

    /**
     * Runs Tesseract once and returns both complete text and per-word rectangles.
     * Rectangles are scaled back to the supplied bitmap's pixel coordinates.
     */
    @Synchronized
    fun recognizeDetailed(bitmap: Bitmap, highContrast: Boolean = false): RussianOcrResult {
        if (!ensureInitialized()) return RussianOcrResult("", emptyList())
        var prepared: Bitmap? = null
        return try {
            prepared = prepareForRecognition(bitmap, highContrast)
            api.setImage(prepared)
            val text = api.getUTF8Text().orEmpty().trim()
            val meanConfidence = api.meanConfidence()
            val scaleX = prepared.width.toFloat() / bitmap.width.coerceAtLeast(1)
            val scaleY = prepared.height.toFloat() / bitmap.height.coerceAtLeast(1)
            val iterator = api.getResultIterator()
            val words = mutableListOf<RussianOcrWord>()
            if (iterator != null) {
                try {
                    iterator.begin()
                    do {
                        val word = iterator.getUTF8Text(PageIteratorLevel.RIL_WORD)
                            ?.trim()
                            .orEmpty()
                        val box = iterator.getBoundingRect(PageIteratorLevel.RIL_WORD)
                        val confidence = iterator.confidence(PageIteratorLevel.RIL_WORD)
                        if (word.isNotBlank() && box.width() > 0 && box.height() > 0) {
                            words += RussianOcrWord(
                                word,
                                Rect(
                                    (box.left / scaleX).toInt().coerceIn(0, bitmap.width),
                                    (box.top / scaleY).toInt().coerceIn(0, bitmap.height),
                                    (box.right / scaleX).toInt().coerceIn(0, bitmap.width),
                                    (box.bottom / scaleY).toInt().coerceIn(0, bitmap.height)
                                ),
                                confidence
                            )
                        }
                    } while (iterator.next(PageIteratorLevel.RIL_WORD))
                } finally {
                    iterator.delete()
                }
            }
            val reliableText = reliableOcrText(words.map { it.text to it.confidence })
            RussianOcrResult(text, words, reliableText, meanConfidence)
        } catch (_: RuntimeException) {
            RussianOcrResult("", emptyList())
        } finally {
            prepared?.recycle()
            api.clear()
        }
    }

    /** Upscale small label text and improve grayscale contrast before Tesseract. */
    private fun prepareForRecognition(source: Bitmap, highContrast: Boolean): Bitmap {
        val scale = max(1f, minOf(2f, 2400f / max(source.width, source.height)))
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val contrast = if (highContrast) 1.8f else 1.2f
        val offset = if (highContrast) -72f else -20f
        val matrix = ColorMatrix().apply {
            setSaturation(0f)
            postConcat(ColorMatrix(floatArrayOf(
                contrast, 0f, 0f, 0f, offset,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        Canvas(output).drawBitmap(source, null, Rect(0, 0, width, height), paint)
        return output
    }

    private fun ensureInitialized(): Boolean {
        if (initialized) return true
        return try {
            val dataDir = File(tessDataDir, "tessdata")
            if (!dataDir.exists()) dataDir.mkdirs()
            val trainedData = File(dataDir, "rus.traineddata")
            if (!trainedData.exists() || trainedData.length() < 500_000L) {
                appContext.assets.open("tessdata/rus.traineddata").use { input ->
                    trainedData.outputStream().use { output -> input.copyTo(output) }
                }
            }
            initialized = api.init(tessDataDir.absolutePath, "rus")
            initialized
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    override fun close() {
        if (initialized) api.recycle()
        initialized = false
    }
}
