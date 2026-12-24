package ru.sostavscan.rf.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrTextTest {
    @Test fun keepsRussianTesseractTextAndDropsLatinGibberish() {
        assertEquals(
            "Состав: свинина, соль",
            mergeOcrText("Состав: свинина, соль", "CocTaB: cBинина, coль")
        )
    }

    @Test fun addsLatinRecognizedECodeWithoutAddingOtherLatinText() {
        assertEquals(
            "Состав: соль\nE621",
            mergeOcrText("Состав: соль", "Ingredients: E621, flavour enhancer")
        )
    }

    @Test fun extractsSeveralDistinctECodeCandidates() {
        assertEquals("E621\nE 250", extractLatinECodeText("E621 E621 E 250"))
    }
    @Test fun dropsLowConfidenceWordsButKeepsOriginalTextAvailableElsewhere() {
        assertEquals(
            "сахар соль E621",
            reliableOcrText(listOf("сахар" to 91f, "ххх" to 22f, "соль" to 76f, "E621" to 88f))
        )
    }

    @Test fun dropsIsolatedGlyphsAndPunctuationArtifacts() {
        assertEquals(
            "молоко",
            reliableOcrText(listOf("м" to 99f, "///" to 99f, "молоко" to 90f, "###" to 99f))
        )
    }

    @Test fun doesNotPromoteLowConfidenceTextEvenWhenItLooksLikeAnIngredient() {
        assertEquals("", reliableOcrText(listOf("глютен" to 44f)))
    }

}
