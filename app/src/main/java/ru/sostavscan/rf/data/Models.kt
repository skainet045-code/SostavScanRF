package ru.sostavscan.rf.data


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
    val isHaram: Boolean = false
)

data class ControlProfile(
    val kidsControl: Boolean = false,
    val halalControl: Boolean = false,
    val noAddedSugar: Boolean = false,
    val allergenControl: Boolean = false,
    val veganControl: Boolean = false
)

enum class MatchStatus { SAFE, CAUTION, AVOID }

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
