package ru.sostavscan.rf.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** Optional local lookup for unverified name/brand data from the user-installed OFF index. */
data class BarcodeIndexEntry(
    val gtin: String,
    val name: String,
    val brand: String?
)

class BarcodeIndexRepository(context: Context) {
    private val appContext = context.applicationContext

    /** Call from Dispatchers.IO: opening the installed database performs disk I/O. */
    fun findByBarcode(value: String): BarcodeIndexEntry? {
        val gtin = Gtin.normalize(value) ?: return null
        return runCatching {
            val file = File(appContext.filesDir, "databases/off_barcode_index.sqlite")
            if (!file.isFile || file.length() == 0L) return null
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
}
