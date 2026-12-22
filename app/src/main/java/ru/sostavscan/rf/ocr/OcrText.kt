package ru.sostavscan.rf.ocr

private val latinECodeRegex = Regex(
    """(?i)(?<![A-Z0-9])E\\s*[-–]?\\s*0*\\d{3,4}\\s*[A-Z]?(?![A-Z0-9])"""
)

/** Keep ML Kit's Latin recognizer from polluting Russian text with Cyrillic look-alike gibberish. */
internal fun extractLatinECodeText(text: String): String =
    latinECodeRegex.findAll(text).map { it.value.trim() }.distinct().joinToString("\n")

/** Russian words come from Tesseract; ML Kit contributes only reliably-shaped E-number candidates. */
internal fun mergeOcrText(russianText: String, latinText: String): String =
    listOf(russianText.trim(), extractLatinECodeText(latinText))
        .filter(String::isNotBlank)
        .distinct()
        .joinToString("\n")
