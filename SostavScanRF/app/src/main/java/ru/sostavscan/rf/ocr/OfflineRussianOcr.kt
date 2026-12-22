package ru.sostavscan.rf.ocr

import android.content.Context
import android.graphics.Bitmap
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
            api.setImage(bitmap)
            api.getUTF8Text().orEmpty().trim()
        } catch (_: RuntimeException) {
            ""
        } finally {
            api.clear()
        }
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
