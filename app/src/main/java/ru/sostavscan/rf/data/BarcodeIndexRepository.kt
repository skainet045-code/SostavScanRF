package ru.sostavscan.rf.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream

/** Optional offline lookup for unreviewed name/brand data from the bundled OFF index. */
data class BarcodeIndexEntry(
    val gtin: String,
    val name: String,
    val brand: String?
)

class BarcodeIndexRepository(context: Context) {
    private val appContext = context.applicationContext

    /** Call from Dispatchers.IO: copying and opening the optional database may perform disk I/O. */
    fun findByBarcode(value: String): BarcodeIndexEntry? {
        val gtin = Gtin.normalize(value) ?: return null
        return runCatching {
            val file = databaseFile() ?: return null
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(
                    "SELECT gtin, name, brand FROM barcode_index WHERE gtin = ? LIMIT 1",
                    arrayOf(gtin)
                ).use { cursor ->
                    if (!cursor.moveToFirst()) null else BarcodeIndexEntry(
                        gtin = cursor.getString(0),
                        name = cursor.getString(1),
                        brand = if (cursor.isNull(2)) null else cursor.getString(2)
                    )
                }
            }
        }.getOrNull()
    }

    private fun databaseFile(): File? = runCatching {
        val target = File(appContext.cacheDir, "off_barcode_index.sqlite")
        if (!target.exists()) {
            appContext.assets.open("off_barcode_index.sqlite").use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
        }
        target.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()
}
