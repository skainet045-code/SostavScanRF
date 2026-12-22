package ru.sostavscan.rf.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.max
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/** On-device Russian + Latin OCR. The traineddata file is bundled into the APK at build time. */
class OfflineRussianOcr(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val tessDataDir = File(appContext.filesDir, "tesseract")
    private val api = TessBaseAPI()
    private var initialized = false

    @Synchronized
    fun recognize(bitmap: Bitmap): String {
        if (!ensureInitialized()) return ""
        return try {
            val prepared = prepareForRecognition(bitmap)
            try {
                api.setImage(prepared)
                api.getUTF8Text().orEmpty().trim()
            } finally {
                prepared.recycle()
            }
        } catch (_: RuntimeException) {
            ""
        } finally {
            api.clear()
        }
    }

    /** Upscale small label text and improve grayscale contrast before Tesseract. */
    private fun prepareForRecognition(source: Bitmap): Bitmap {
        val scale = max(1f, minOf(2f, 2400f / max(source.width, source.height)))
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply {
            setSaturation(0f)
            postConcat(ColorMatrix(floatArrayOf(
                1.2f, 0f, 0f, 0f, -20f,
                0f, 1.2f, 0f, 0f, -20f,
                0f, 0f, 1.2f, 0f, -20f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        Canvas(output).drawBitmap(source, null, android.graphics.Rect(0, 0, width, height), paint)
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
            initialized = api.init(tessDataDir.absolutePath, "rus+eng")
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
