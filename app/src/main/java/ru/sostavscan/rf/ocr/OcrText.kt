package ru.sostavscan.rf.ocr

private val latinECodeRegex = Regex(
    """(?i)(?<![A-Z0-9])E\\s*[-–]?\\s*0*\\d{3,4}[A-Z]?(?![A-Z0-9])"""
)

/** Words below this Tesseract confidence are shown to the user but are not used for matching. */
internal const val MIN_OCR_WORD_CONFIDENCE = 45f

/**
 * Keep high-confidence words and discard isolated glyphs / punctuation fragments that commonly
 * appear when the label is blurred, reflective, or outside the camera's focus area.
 * The original OCR text is retained separately for manual correction.
 */
internal fun reliableOcrText(words: List<Pair<String, Float>>): String =
    words.asSequence()
        .filter { (word, confidence) ->
            val token = word.trim()
            val usefulChars = token.count { it.isLetterOrDigit() }
            val allowedChars = token.count { it.isLetterOrDigit() || it in "-–—.,:%/()'’" }
            confidence >= MIN_OCR_WORD_CONFIDENCE &&
                usefulChars >= 2 &&
                token.isNotEmpty() &&
                allowedChars.toFloat() / token.length >= 0.75f
        }
        .map { it.first.trim() }
        .filter(String::isNotBlank)
        .joinToString(" ")

/** Keep ML Kit's Latin recognizer from polluting Russian text with Cyrillic look-alike gibberish. */
internal fun extractLatinECodeText(text: String): String =
    latinECodeRegex.findAll(text).map { it.value.trim() }.distinct().joinToString("\\n")

/** Russian words come from Tesseract; ML Kit contributes only reliably-shaped E-number candidates. */
internal fun mergeOcrText(russianText: String, latinText: String): String =
    listOf(russianText.trim(), extractLatinECodeText(latinText))
        .filter(String::isNotBlank)
        .distinct()
        .joinToString("\\n")
