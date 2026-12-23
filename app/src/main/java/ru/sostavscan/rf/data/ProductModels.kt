package ru.sostavscan.rf.data

/**
 * A locally catalogued retail product. Nullable nutrition values mean "not supplied",
 * never zero. Nutrition units are per 100 g or 100 ml as declared by the package.
 */
data class ProductRecord(
    val gtin: String,
    val name: String,
    val brand: String? = null,
    val ingredients: String? = null,
    val servingBasis: String = "100 g",
    val energyKcal: Double? = null,
    val fatGrams: Double? = null,
    val saturatedFatGrams: Double? = null,
    val carbohydrateGrams: Double? = null,
    val sugarsGrams: Double? = null,
    val fiberGrams: Double? = null,
    val proteinGrams: Double? = null,
    val saltGrams: Double? = null,
    val sourceName: String? = null,
    val sourceUrl: String? = null,
    val sourceLicense: String? = null,
    val reviewedAt: String? = null
)


/** Source metadata is trusted only when all three fields are complete and valid. */
data class ProductEvidenceMetadata(
    val sourceName: String,
    val sourceUrl: String,
    val sourceLicense: String,
    val reviewedAt: String
) {
    companion object {
        fun parse(sourceName: String?, sourceUrl: String?, sourceLicense: String?, reviewedAt: String?): ProductEvidenceMetadata? {
            val name = sourceName?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
            val urlText = sourceUrl?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
            val license = sourceLicense?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
            val dateText = reviewedAt?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
            val uri = runCatching { java.net.URI(urlText) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
            val date = runCatching { java.time.LocalDate.parse(dateText) }.getOrNull() ?: return null
            if (date.toString() != dateText) return null
            return ProductEvidenceMetadata(name, uri.toASCIIString(), license, dateText)
        }
    }
}

/** GTIN-8/12/13/14 validation, including the GS1 modulo-10 check digit. */
object Gtin {
    private val supportedLengths = setOf(8, 12, 13, 14)

    fun normalize(value: String): String? {
        val digits = value.filterNot { it.isWhitespace() }
        if (digits.length !in supportedLengths || digits.any { it !in '0'..'9' }) return null
        return digits.takeIf(::hasValidCheckDigit)
    }

    fun hasValidCheckDigit(value: String): Boolean {
        if (value.length !in supportedLengths || value.any { it !in '0'..'9' }) return false
        val payload = value.dropLast(1)
        val expected = payload.reversed().mapIndexed { index, char ->
            char.digitToInt() * if (index % 2 == 0) 3 else 1
        }.sum().let { (10 - it % 10) % 10 }
        return value.last().digitToInt() == expected
    }
}
