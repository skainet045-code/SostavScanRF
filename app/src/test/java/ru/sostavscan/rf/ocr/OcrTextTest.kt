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
}
