package ru.sostavscan.rf.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/** Optional offline lookup for unreviewed name/brand data from the bundled OFF index. */
data class BarcodeIndexEntry(
    val gtin: String,
    val name: String,
    val brand: String?
)

class BarcodeIndexRepository(context: Context) {
    private val appContext = context.applicationContext
    private val fileLock = Any()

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

    private fun databaseFile(): File? = synchronized(fileLock) {
        runCatching {
            val target = File(appContext.cacheDir, "off_barcode_index.sqlite")
            if (!target.isFile || target.length() == 0L) {
                val temporary = File(appContext.cacheDir, "off_barcode_index.sqlite.tmp")
                temporary.delete()
                appContext.assets.open("off_barcode_index.sqlite.gz.bin").use { asset ->
                    GZIPInputStream(asset).use { input ->
                        FileOutputStream(temporary).use { output -> input.copyTo(output) }
                    }
                }
                if (temporary.length() == 0L || !temporary.renameTo(target)) {
                    temporary.delete()
                    return@synchronized null
                }
            }
            target.takeIf { it.isFile && it.length() > 0L }
        }.getOrNull()
    }
}
