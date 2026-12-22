package ru.sostavscan.rf.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LocalStorage(context: Context) {
    private val prefs = context.getSharedPreferences("sostavscan_local", Context.MODE_PRIVATE)

    fun loadProfile() = ControlProfile(
        kidsControl = prefs.getBoolean("kids", false),
        halalControl = prefs.getBoolean("halal", false),
        noAddedSugar = prefs.getBoolean("sugar", false),
        allergenControl = prefs.getBoolean("allergens", false)
    )

    fun saveProfile(profile: ControlProfile) {
        prefs.edit()
            .putBoolean("kids", profile.kidsControl)
            .putBoolean("halal", profile.halalControl)
            .putBoolean("sugar", profile.noAddedSugar)
            .putBoolean("allergens", profile.allergenControl)
            .apply()
    }

    fun loadHistory(): List<ScanHistoryEntry> {
        val array = runCatching { JSONArray(prefs.getString("history", "[]")) }.getOrElse { JSONArray() }
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val names = item.optJSONArray("matchedNames") ?: JSONArray()
                add(
                    ScanHistoryEntry(
                        id = item.optLong("id"),
                        scannedAt = item.optLong("scannedAt"),
                        rawText = item.optString("rawText"),
                        matchedNames = (0 until names.length()).map { names.optString(it) },
                        verdict = item.optString("verdict"),
                        listType = item.optString("listType").takeIf(String::isNotBlank),
                        matchedDetails = (0 until (item.optJSONArray("matchedDetails") ?: JSONArray()).length())
                            .map { (item.optJSONArray("matchedDetails") ?: JSONArray()).optString(it) },
                        profileSummary = item.optString("profileSummary")
                    )
                )
            }
        }.sortedByDescending { it.scannedAt }
    }

    fun saveHistory(entries: List<ScanHistoryEntry>) {
        val array = JSONArray()
        entries.take(100).forEach { entry ->
            val names = JSONArray().apply { entry.matchedNames.forEach(::put) }
            array.put(JSONObject().apply {
                put("id", entry.id)
                put("scannedAt", entry.scannedAt)
                put("rawText", entry.rawText)
                put("matchedNames", names)
                put("verdict", entry.verdict)
                put("listType", entry.listType ?: "")
                put("matchedDetails", JSONArray().apply { entry.matchedDetails.forEach(::put) })
                put("profileSummary", entry.profileSummary)
            })
        }
        prefs.edit().putString("history", array.toString()).apply()
    }
}
