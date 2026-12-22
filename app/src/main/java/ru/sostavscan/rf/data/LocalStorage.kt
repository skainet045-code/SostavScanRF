package ru.sostavscan.rf.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LocalStorage(context: Context) {
    private companion object {
        const val MAX_RAW_TEXT_LENGTH = 8_000
    }

    private val prefs = context.getSharedPreferences("sostavscan_local", Context.MODE_PRIVATE)

    fun loadProfile() = ControlProfile(
        kidsControl = prefs.getBoolean("kids", false),
        halalControl = prefs.getBoolean("halal", false),
        noAddedSugar = prefs.getBoolean("sugar", false),
        allergenControl = prefs.getBoolean("allergens", false),
        veganControl = prefs.getBoolean("vegan", false)
    )

    fun saveProfile(profile: ControlProfile) {
        prefs.edit()
            .putBoolean("kids", profile.kidsControl)
            .putBoolean("halal", profile.halalControl)
            .putBoolean("sugar", profile.noAddedSugar)
            .putBoolean("allergens", profile.allergenControl)
            .putBoolean("vegan", profile.veganControl)
            .apply()
    }

    fun loadHistory(): List<ScanHistoryEntry> {
        val array = runCatching { JSONArray(prefs.getString("history", "[]")) }.getOrElse { JSONArray() }
        return buildList {
            for (i in 0 until minOf(array.length(), 100)) {
                val item = array.optJSONObject(i) ?: continue
                val names = item.optJSONArray("matchedNames") ?: JSONArray()
                runCatching {
                    val details = item.optJSONArray("matchedDetails") ?: JSONArray()
                    ScanHistoryEntry(
                        id = item.optLong("id").takeIf { it > 0L } ?: return@runCatching null,
                        scannedAt = item.optLong("scannedAt").takeIf { it > 0L } ?: return@runCatching null,
                        rawText = item.optString("rawText").takeIf { it != "null" }?.take(MAX_RAW_TEXT_LENGTH) ?: "",
                        matchedNames = (0 until minOf(names.length(), 100))
                            .map { names.optString(it).take(180) }.filter { it != "null" },
                        verdict = item.optString("verdict").takeIf { it != "null" }?.take(500) ?: "Оценка не сохранена",
                        listType = item.optString("listType").takeIf { it.isNotBlank() && it != "null" }?.take(40),
                        matchedDetails = (0 until minOf(details.length(), 100))
                            .map { details.optString(it).take(1200) }.filter { it != "null" },
                        profileSummary = item.optString("profileSummary").takeIf { it != "null" }?.take(250) ?: ""
                    )
                }.getOrNull()?.let(::add)
            }
        }.sortedByDescending { it.scannedAt }
    }

    fun saveHistory(entries: List<ScanHistoryEntry>) {
        val array = JSONArray()
        entries.take(100).forEach { entry ->
            val names = JSONArray().apply {
                entry.matchedNames.take(100).forEach { put(it.take(180)) }
            }
            val details = JSONArray().apply {
                entry.matchedDetails.take(100).forEach { put(it.take(1200)) }
            }
            array.put(JSONObject().apply {
                put("id", entry.id)
                put("scannedAt", entry.scannedAt)
                // Bound persisted payload size so a long OCR capture cannot exhaust SharedPreferences.
                put("rawText", entry.rawText.take(MAX_RAW_TEXT_LENGTH))
                put("matchedNames", names)
                put("verdict", entry.verdict.take(500))
                put("listType", entry.listType?.take(40) ?: "")
                put("matchedDetails", details)
                put("profileSummary", entry.profileSummary.take(250))
            })
        }
        prefs.edit().putString("history", array.toString()).apply()
    }
}
