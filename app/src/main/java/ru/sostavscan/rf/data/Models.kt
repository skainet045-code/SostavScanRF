package ru.sostavscan.rf.data

import java.net.URI
import java.time.LocalDate


data class Additive(
    val id: String,
    val code: String,
    val name: String,
    val synonyms: List<String>,
    val category: String,
    val hazard: String,
    val description: String,
    val purpose: String,
    val kidsSafe: Boolean,
    val isHalal: Boolean,
    val isVegan: Boolean,
    val hasSugar: Boolean,
    val isAllergen: Boolean,
    val isHaram: Boolean = false,
    val evidenceLevel: EvidenceLevel = EvidenceLevel.NOT_REVIEWED,
    val evidenceSource: String? = null,
    val evidenceUrl: String? = null,
    val reviewedAt: String? = null
)

data class ControlProfile(
    val kidsControl: Boolean = false,
    val halalControl: Boolean = false,
    val noAddedSugar: Boolean = false,
    val allergenControl: Boolean = false,
    val veganControl: Boolean = false
)

enum class MatchStatus { SAFE, CAUTION, AVOID }

/** Evidence attached to a catalogue record; independent from its heuristic risk label. */
enum class EvidenceLevel(val labelRu: String) {
    NOT_REVIEWED("Источник не проверен"),
    VERIFIED_PRIMARY("Проверено по первичному источнику"),
    VERIFIED_SECONDARY("Проверено по вторичному источнику");

    companion object {
        /**
         * Never trust a verified status unless all provenance fields are valid.
         * Unknown levels, incomplete citations and malformed URLs/dates fall back
         * to NOT_REVIEWED rather than implying a source was checked.
         */
        fun fromMetadata(
            level: String?,
            source: String?,
            url: String?,
            reviewedAt: String?
        ): EvidenceLevel {
            val parsedLevel = entries.firstOrNull {
                it.name.equals(level?.trim(), ignoreCase = true)
            } ?: return NOT_REVIEWED

            if (parsedLevel == NOT_REVIEWED ||
                source.isNullOrBlank() ||
                source.trim().equals("null", ignoreCase = true) ||
                url.isNullOrBlank() ||
                reviewedAt.isNullOrBlank()
            ) return NOT_REVIEWED

            val hasHttpsHost = runCatching {
                val uri = URI(url.trim())
                uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
            }.getOrDefault(false)
            val hasIsoDate = runCatching {
                val value = reviewedAt.trim()
                LocalDate.parse(value).toString() == value
            }.getOrDefault(false)

            return if (hasHttpsHost && hasIsoDate) parsedLevel else NOT_REVIEWED
        }
    }
}

/** How the local matcher found an ingredient; this is not OCR engine confidence. */
enum class MatchConfidence { EXACT_CODE, EXACT_NAME, SYNONYM, FUZZY }

data class IngredientMatch(
    val additive: Additive,
    val status: MatchStatus,
    val reason: String? = null,
    val warning: String? = null,
    val profileConflict: Boolean = false,
    val confidence: MatchConfidence = MatchConfidence.EXACT_NAME
)

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class FoundIngredient(
    val match: IngredientMatch,
    val bounds: NormalizedBox?
)

data class ScanHistoryEntry(
    val id: Long,
    val scannedAt: Long,
    val rawText: String,
    val matchedNames: List<String>,
    val verdict: String,
    val listType: String? = null,
    val matchedDetails: List<String> = emptyList(),
    val profileSummary: String = ""
)
