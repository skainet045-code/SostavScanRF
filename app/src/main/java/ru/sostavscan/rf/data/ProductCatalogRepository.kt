package ru.sostavscan.rf.data

import android.content.Context
import org.json.JSONArray

/** Reads only the bundled catalogue. No network lookup or silent remote fallback exists. */
class ProductCatalogRepository(context: Context) {
    private val records: Map<String, ProductRecord> = context.assets
        .open("products_db.json")
        .bufferedReader()
        .use { JSONArray(it.readText()) }
        .let { array ->
            buildMap {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val gtin = Gtin.normalize(item.optString("gtin")) ?: continue
                    val name = item.optString("name").trim()
                    if (name.isBlank() || containsKey(gtin)) continue
                    val evidence = ProductEvidenceMetadata.parse(
                        item.optString("sourceName").nullableText(),
                        item.optString("sourceUrl").nullableText(),
                        item.optString("sourceLicense").nullableText(),
                        item.optString("reviewedAt").nullableText()
                    )
                    put(gtin, ProductRecord(
                        gtin = gtin,
                        name = name,
                        brand = item.optString("brand").nullableText(),
                        ingredients = item.optString("ingredients").nullableText(),
                        servingBasis = item.optString("servingBasis", "100 g").ifBlank { "100 g" },
                        energyKcal = item.optNullableDouble("energyKcal"),
                        fatGrams = item.optNullableDouble("fatGrams"),
                        saturatedFatGrams = item.optNullableDouble("saturatedFatGrams"),
                        carbohydrateGrams = item.optNullableDouble("carbohydrateGrams"),
                        sugarsGrams = item.optNullableDouble("sugarsGrams"),
                        fiberGrams = item.optNullableDouble("fiberGrams"),
                        proteinGrams = item.optNullableDouble("proteinGrams"),
                        saltGrams = item.optNullableDouble("saltGrams"),
                        sourceName = evidence?.sourceName,
                        sourceUrl = evidence?.sourceUrl,
                        sourceLicense = evidence?.sourceLicense,
                        reviewedAt = evidence?.reviewedAt
                    ))
                }
            }
        }

    fun findByBarcode(value: String): ProductRecord? =
        Gtin.normalize(value)?.let(records::get)

    fun all(): List<ProductRecord> = records.values.toList()
}

private fun String.nullableText(): String? =
    trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

private fun org.json.JSONObject.optNullableDouble(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN)
    return value.takeIf { it.isFinite() && it >= 0.0 }
}
