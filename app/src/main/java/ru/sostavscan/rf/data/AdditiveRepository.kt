package ru.sostavscan.rf.data

import android.content.Context
import org.json.JSONArray

class AdditiveRepository(context: Context) {
    val all: List<Additive> = context.assets.open("additives_db.json").bufferedReader().use { reader ->
        val array = JSONArray(reader.readText())
        buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val aliases = item.optJSONArray("synonyms") ?: JSONArray()
                val source = item.optString("evidenceSource").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                val url = item.optString("evidenceUrl").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                val reviewedAt = item.optString("reviewedAt").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                val evidenceLevel = EvidenceLevel.fromMetadata(
                    item.optString("evidenceLevel").takeIf { it.isNotBlank() && it != "null" },
                    source,
                    url,
                    reviewedAt
                )
                add(
                    Additive(
                        id = item.optString("id"),
                        code = item.optString("code"),
                        name = item.optString("name"),
                        synonyms = (0 until aliases.length()).mapNotNull { aliases.optString(it).takeIf(String::isNotBlank) },
                        category = item.optString("category"),
                        hazard = item.optString("hazard", "MEDIUM"),
                        description = item.optString("description"),
                        purpose = item.optString("purpose"),
                        kidsSafe = item.optBoolean("kidsSafe", true),
                        isHalal = item.optBoolean("isHalal", false),
                        isVegan = item.optBoolean("isVegan", false),
                        hasSugar = item.optBoolean("hasSugar", false),
                        isAllergen = item.optBoolean("isAllergen", false),
                        isHaram = item.optBoolean("isHaram", false),
                        evidenceLevel = evidenceLevel,
                        evidenceSource = source.takeIf { evidenceLevel != EvidenceLevel.NOT_REVIEWED },
                        evidenceUrl = url.takeIf { evidenceLevel != EvidenceLevel.NOT_REVIEWED },
                        reviewedAt = reviewedAt.takeIf { evidenceLevel != EvidenceLevel.NOT_REVIEWED }
                    )
                )
            }
        }
    }
}
