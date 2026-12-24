package ru.sostavscan.rf.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Downloads the official compact OFF mobile export and builds an on-device
 * barcode/name index. The raw export is streamed directly into SQLite and is
 * never retained on disk. Product names/brands remain unverified community data.
 */
class OfflineDatabaseDownloadRepository(context: Context) {
    private val appContext = context.applicationContext
    private val installedFile = File(appContext.filesDir, "databases/off_barcode_index.sqlite")
    private val sourceUrl =
        "https://openfoodfacts-ds.s3.eu-west-3.amazonaws.com/openfoodfacts-mobile-dump-products.tsv.gz"

    fun isInstalled(): Boolean = installedFile.isFile && installedFile.length() > 0L

    suspend fun downloadAndInstall(onProgress: (Long) -> Unit): Long = withContext(Dispatchers.IO) {
        val connection = (URL(sourceUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 120_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "SostavScanRF/1.0 (offline catalog downloader)")
        }
        val parent = installedFile.parentFile ?: error("Cannot access app database directory")
        check(parent.mkdirs() || parent.isDirectory) { "Cannot create database directory" }
        val temporary = File(parent, "off_barcode_index.sqlite.download")
        temporary.delete()
        var inserted = 0L
        val coroutineContext = currentCoroutineContext()
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Сервер вернул HTTP ${connection.responseCode}"
            }
            val database = SQLiteDatabase.openOrCreateDatabase(temporary.absolutePath, null)
            try {
                database.rawQuery("PRAGMA journal_mode=OFF", null).use { it.moveToFirst() }
                database.execSQL("PRAGMA synchronous=OFF")
                database.execSQL("CREATE TABLE barcode_index (gtin TEXT PRIMARY KEY, name TEXT NOT NULL, brand TEXT)")
                database.execSQL("CREATE TABLE dataset_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                database.execSQL(
                    "INSERT INTO dataset_metadata(key, value) VALUES (?, ?)",
                    arrayOf("source", "Open Food Facts (community-contributed product data)")
                )
                database.execSQL(
                    "INSERT INTO dataset_metadata(key, value) VALUES (?, ?)",
                    arrayOf("license", "ODbL-1.0 database; DbCL-1.0 individual contents")
                )
                database.execSQL("INSERT INTO dataset_metadata(key, value) VALUES ('schema_version', '1')")
                database.execSQL("INSERT INTO dataset_metadata(key, value) VALUES ('verification', 'unverified')")
                database.beginTransaction()
                try {
                    val stream = GZIPInputStream(connection.inputStream)
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 128 * 1024).use { reader ->
                        val header = reader.readLine()?.let(::parseTsv)
                            ?: error("Файл каталога пуст")
                        val codeColumn = header.indexOf("code").takeIf { it >= 0 }
                            ?: header.indexOf("barcode")
                        val nameColumn = header.indexOf("product_name")
                        val englishNameColumn = header.indexOf("product_name_en")
                        val brandColumn = header.indexOf("brands")
                        check(codeColumn >= 0 && (nameColumn >= 0 || englishNameColumn >= 0)) {
                            "Формат выгрузки Open Food Facts изменился"
                        }
                        var rows = 0L
                        reader.forEachLine { line ->
                            rows++
                            if (rows % 50_000L == 0L) {
                                coroutineContext.ensureActive()
                                onProgress(rows)
                            }
                            val fields = parseTsv(line)
                            val rawCode = fields.getOrNull(codeColumn).orEmpty().trim()
                            val gtin = Gtin.normalize(rawCode) ?: return@forEachLine
                            val name = extractName(fields.getOrNull(nameColumn))
                                ?: extractName(fields.getOrNull(englishNameColumn))
                                ?: return@forEachLine
                            val brand = fields.getOrNull(brandColumn)?.trim()?.takeIf { it.isNotEmpty() }
                            database.execSQL(
                                "INSERT OR IGNORE INTO barcode_index(gtin, name, brand) VALUES (?, ?, ?)",
                                arrayOf(gtin, name, brand)
                            )
                            inserted++
                            if (inserted % 2_000L == 0L) {
                                database.yieldIfContendedSafely()
                            }
                        }
                    }
                    check(inserted > 1_000L) { "Выгрузка не содержит ожидаемого количества товаров" }
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
                database.execSQL("ANALYZE")
            } finally {
                database.close()
            }
            val checkDb = SQLiteDatabase.openDatabase(temporary.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                checkDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                    check(cursor.moveToFirst() && cursor.getString(0) == "ok") {
                        "Проверка целостности базы не пройдена"
                    }
                }
            } finally {
                checkDb.close()
            }
            val backup = File(parent, "off_barcode_index.sqlite.previous")
            backup.delete()
            val hadPrevious = installedFile.exists()
            if (hadPrevious) {
                check(installedFile.renameTo(backup)) { "Не удалось сохранить предыдущую базу" }
            }
            if (!temporary.renameTo(installedFile)) {
                if (hadPrevious) backup.renameTo(installedFile)
                error("Не удалось установить базу данных")
            }
            backup.delete()
            onProgress(inserted)
            inserted
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun extractName(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val localized = runCatching { JSONArray(value) }.getOrNull()
        if (localized != null) {
            for (preferred in listOf("main", "en", "ru")) {
                for (index in 0 until localized.length()) {
                    val item = localized.optJSONObject(index) ?: continue
                    if (item.optString("lang") == preferred) {
                        item.optString("text").trim().takeIf { it.isNotEmpty() }?.let { return it }
                    }
                }
            }
            for (index in 0 until localized.length()) {
                localized.optJSONObject(index)?.optString("text")?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        val objectValue = runCatching { JSONObject(value) }.getOrNull()
        if (objectValue != null) {
            objectValue.optString("text").trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        return value.takeIf { !it.startsWith("[") && !it.startsWith("{") }
    }

    /** Minimal RFC-4180 field parser with tab delimiter and quoted-field escaping. */
    private fun parseTsv(line: String): List<String> {
        val result = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && quoted && index + 1 < line.length && line[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == '\t' && !quoted -> {
                    result.add(field.toString())
                    field.setLength(0)
                }
                else -> field.append(char)
            }
            index++
        }
        result.add(field.toString())
        return result
    }
}
