package ru.sostavscan.rf.data

import java.util.Locale
import kotlin.math.min

/** Offline ingredient matcher. Handles Cyrillic E/Latin E, separators, aliases and small OCR typos. */
class IngredientMatcher(private val additives: List<Additive>) {
    fun normalize(input: String): String = input
        .uppercase(Locale.ROOT)
        .replace('Ё', 'Е')
        .replace('Е', 'E')
        .replace('—', '-')
        .replace('–', '-')
        // Re-map visually similar OCR glyphs only inside E-code candidates.
        .replace(Regex("(?<![A-Z0-9])E[- \\t]*([A-ZА-Я0-9]{3,5})(?![A-ZА-Я0-9])")) { match ->
            val body = match.groupValues[1]
            if (body.any(Char::isDigit)) "E" + body.map { char -> when (char) {
                'З' -> '3'
                'О' -> '0'
                'Б' -> '6'
                'I', 'І', '|' -> '1'
                else -> char
            } }.joinToString("") else match.value
        }
        // Join words split by a printed end-of-line hyphen before normalizing whitespace.
        .replace(Regex("(?<=[A-ZА-Я])-[ \\t\\u00A0]*(?:\\r\\n|\\n|\\r)[ \\t\\u00A0]*(?=[A-ZА-Я])"), "")
        // OCR may put the E-code prefix and its digits on separate physical lines.
        .replace(Regex("(?<![A-Z0-9])E-?[ \\t\\u00A0]*\\R[ \\t\\u00A0]*(?=\\d)"), "E")
        .replace(Regex("[\u00A0\t\r\n]+"), " ")
        .replace(Regex("[^A-ZА-Я0-9]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    fun search(query: String): List<Additive> {
        val normalized = normalize(query)
        if (normalized.isBlank()) return emptyList()
        val code = extractCode(normalized)
        return additives.filter { additive ->
            (code != null && normalizeCode(additive.code) == code) ||
                sequenceOf(additive.name).plus(additive.synonyms.asSequence()).any { alias ->
                    val normalizedAlias = normalize(alias)
                    normalizedAlias.contains(normalized) || normalized.contains(normalizedAlias)
                }
        }.distinctBy { it.id }
    }

    fun findMatches(text: String, profile: ControlProfile = ControlProfile()): List<IngredientMatch> {
        if (text.isBlank()) return emptyList()
        val normalized = normalize(text)
        val found = linkedMapOf<String, Pair<Additive, MatchConfidence>>()
        val codes = Regex("(?<![A-Z0-9])E\\s*[- ]?\\s*0*(\\d{3,4})\\s*([A-ZА-Я]?)(?![A-ZА-Я0-9])").findAll(normalized)
            .map { "E" + it.groupValues[1] + normalizeSuffix(it.groupValues[2]) }
            .toSet()
        additives.forEach { additive ->
            val additiveCode = normalizeCode(additive.code)
            if (additiveCode.isNotBlank() && additiveCode in codes) {
                found[additive.id] = additive to MatchConfidence.EXACT_CODE
            }
        }

        val paddedText = " $normalized "
        additives.forEach { additive ->
            val aliases = sequenceOf(additive.name to MatchConfidence.EXACT_NAME)
                .plus(additive.synonyms.asSequence().map { it to MatchConfidence.SYNONYM })
            val exact = aliases.firstOrNull { (alias, _) ->
                val candidate = normalize(alias)
                candidate.length >= 3 && paddedText.contains(" $candidate ")
            }
            val fuzzyMinLength = if (additive.hasSugar) 5 else 7
            val fuzzyMinWordLength = if (additive.hasSugar) 5 else 6
            val fuzzy = if (exact == null) aliases.firstOrNull { (alias, _) ->
                val candidate = normalize(alias)
                candidate.length >= fuzzyMinLength &&
                    fuzzyPhraseMatch(normalized, candidate, fuzzyMinWordLength)
            } else null
            val confidence = exact?.second ?: fuzzy?.let { MatchConfidence.FUZZY }
            if (confidence != null) {
                val previous = found[additive.id]
                if (previous == null || confidence.ordinal < previous.second.ordinal) {
                    found[additive.id] = additive to confidence
                }
            }
        }
        return found.values.map { (additive, confidence) -> evaluate(additive, profile, confidence) }
            .sortedWith(compareBy<IngredientMatch> { it.status.ordinal }.thenBy { it.additive.code }.thenBy { it.additive.name })
    }

    fun evaluate(additive: Additive, profile: ControlProfile, confidence: MatchConfidence = MatchConfidence.EXACT_NAME): IngredientMatch {
        val kidsWarning = if (profile.kidsControl && !additive.kidsSafe) {
            "Для этого красителя предусмотрено специальное предупреждение на маркировке о возможном влиянии на активность и внимание детей"
        } else null
        val profileReasons = buildList {
            if (profile.halalControl && additive.isHaram) {
                add("Запрещённый ингредиент: свинина и продукты её переработки не являются халяль")
            } else if (profile.halalControl && !additive.isHalal) {
                add("Халяль-статус не подтверждён справочником; проверьте сертификат и происхождение сырья")
            }
            if (profile.noAddedSugar && additive.hasSugar) {
                add("Содержит сахар или сахарный ингредиент")
            }
            if (profile.allergenControl && additive.isAllergen) {
                add("Компонент из списка аллергенов")
            }
            if (profile.veganControl && !additive.isVegan) {
                add("Веганский статус не подтверждён: возможно животное или неопределённое происхождение; уточните у производителя")
            }
        }
        val profileReason = profileReasons.joinToString("; ").ifBlank { null }
        val normalizedHazard = additive.hazard.trim().uppercase(Locale.ROOT)
        val insufficientData = normalizedHazard !in setOf("LOW", "MEDIUM", "HIGH")
        val riskReason = when {
            insufficientData -> "Недостаточно данных для оценки безопасности этого компонента"
            normalizedHazard == "HIGH" -> "В справочнике указан повышенный уровень риска; учитывайте описание и условия применения"
            normalizedHazard == "MEDIUM" -> "Есть основания для осторожности; значение имеют количество и частота употребления"
            else -> null
        }
        val definiteProfileConflict =
            (profile.halalControl && additive.isHaram) ||
                (profile.noAddedSugar && additive.hasSugar) ||
                (profile.allergenControl && additive.isAllergen)
        val status = when {
            definiteProfileConflict || normalizedHazard == "HIGH" -> MatchStatus.AVOID
            normalizedHazard == "MEDIUM" || kidsWarning != null || insufficientData ||
                (profile.halalControl && !additive.isHalal) ||
                (profile.veganControl && !additive.isVegan) -> MatchStatus.CAUTION
            else -> MatchStatus.SAFE
        }
        return IngredientMatch(additive, status, profileReason ?: riskReason, kidsWarning, profileConflict = profileReason != null, confidence = confidence)
    }

    private fun extractCode(normalized: String): String? {
        // Search fields often contain only a code; compacting separators first avoids
        // losing an OCR-spaced suffix such as "E 150 A" or "Е-150 А".
        val compact = normalized.replace(Regex("[^A-ZА-Я0-9]"), "")
        val standalone = Regex("^E0*(\\d{3,4})([A-ZА-Я]?)$").matchEntire(compact)
        if (standalone != null) {
            return "E" + standalone.groupValues[1] + normalizeSuffix(standalone.groupValues[2])
        }

        // Also support a code embedded in a longer search phrase.
        val embedded = Regex("(?<![A-Z0-9])E[\\s-]*0*(\\d{3,4})[\\s-]*([A-ZА-Я]?)(?![A-ZА-Я0-9])")
            .find(normalized) ?: return null
        return "E" + embedded.groupValues[1] + normalizeSuffix(embedded.groupValues[2])
    }

    private fun normalizeSuffix(value: String): String = when (value) {
        "А" -> "A"
        "В" -> "B"
        "С" -> "C"
        "Е" -> "E"
        "Н" -> "H"
        "К" -> "K"
        "М" -> "M"
        "О" -> "O"
        "Р" -> "P"
        "Т" -> "T"
        "Х" -> "X"
        "У" -> "Y"
        else -> value
    }

    private fun normalizeCode(code: String): String = normalize(code).replace(" ", "").replace("-", "")

    private fun fuzzyPhraseMatch(haystack: String, phrase: String, minWordLength: Int = 6): Boolean {
        if (haystack.contains(phrase)) return true
        val phraseWords = phrase.split(' ').filter(String::isNotBlank)
        val tokens = haystack.split(' ').filter(String::isNotBlank)
        if (phraseWords.isEmpty() || tokens.size < phraseWords.size) return false

        // OCR-tolerant matching is deliberately local and ordered: words from an
        // alias must be adjacent and in the same order. Across the whole phrase,
        // allow at most one one-character edit to avoid loose ingredient matches.
        for (start in 0..(tokens.size - phraseWords.size)) {
            var editsUsed = 0
            var matches = true
            for (offset in phraseWords.indices) {
                val expected = phraseWords[offset]
                val actual = tokens[start + offset]
                if (expected == actual) continue
                if (expected.length < minWordLength || actual.length < minWordLength ||
                    min(expected.length, actual.length) < minWordLength ||
                    !levenshteinAtMostOne(expected, actual) || editsUsed == 1
                ) {
                    matches = false
                    break
                }
                editsUsed++
            }
            if (matches) return true
        }
        return false
    }

    private fun levenshteinAtMostOne(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++ } else {
                edits++
                if (edits > 1) return false
                if (a.length > b.length) i++ else if (b.length > a.length) j++ else { i++; j++ }
            }
        }
        if (i < a.length || j < b.length) edits++
        return edits <= 1
    }
}
