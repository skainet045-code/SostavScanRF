package ru.sostavscan.rf.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GtinTest {
    @Test fun acceptsValidGtin8() {
        assertEquals("96385074", Gtin.normalize("96385074"))
    }

    @Test fun acceptsValidGtin12() {
        assertEquals("036000291452", Gtin.normalize("036000291452"))
    }

    @Test fun acceptsValidGtin13() {
        assertEquals("4006381333931", Gtin.normalize("4006381333931"))
    }

    @Test fun acceptsValidGtin14() {
        assertEquals("10012345678902", Gtin.normalize("10012345678902"))
    }

    @Test fun rejectsInvalidCheckDigit() {
        assertNull(Gtin.normalize("4006381333932"))
        assertFalse(Gtin.hasValidCheckDigit("036000291453"))
    }

    @Test fun rejectsUnsupportedLengthsAndNonDigits() {
        assertNull(Gtin.normalize("1234567"))
        assertNull(Gtin.normalize("123456789"))
        assertNull(Gtin.normalize("40063813339A1"))
    }

    @Test fun removesWhitespaceButDoesNotGuessOrRepairDigits() {
        assertEquals("4006381333931", Gtin.normalize(" 4006 3813 3393 1 "))
        assertNull(Gtin.normalize("4006381333932"))
    }
    @Test fun acceptsCompleteProductEvidenceMetadata() {
        val evidence = ProductEvidenceMetadata.parse(
            "Official product label", "https://example.org/products/123", "Manufacturer label / permission", "2026-12-23"
        )
        assertEquals("Official product label", evidence?.sourceName)
        assertEquals("https://example.org/products/123", evidence?.sourceUrl)
        assertEquals("Manufacturer label / permission", evidence?.sourceLicense)
        assertEquals("2026-12-23", evidence?.reviewedAt)
    }

    @Test fun rejectsIncompleteProductEvidenceMetadata() {
        assertNull(ProductEvidenceMetadata.parse("Source", null, "Permission", "2026-12-23"))
        assertNull(ProductEvidenceMetadata.parse("Source", "https://example.org", "Permission", null))
        assertNull(ProductEvidenceMetadata.parse("Source", "https://example.org", null, "2026-12-23"))
        assertNull(ProductEvidenceMetadata.parse(null, "https://example.org", "Permission", "2026-12-23"))
    }

    @Test fun rejectsUnsafeOrMalformedProductEvidenceUrls() {
        assertNull(ProductEvidenceMetadata.parse("Source", "http://example.org", "Permission", "2026-12-23"))
        assertNull(ProductEvidenceMetadata.parse("Source", "https:///missing-host", "Permission", "2026-12-23"))
        assertNull(ProductEvidenceMetadata.parse("Source", "https://user:pass@example.org", "Permission", "2026-12-23"))
    }

    @Test fun rejectsInvalidProductEvidenceDatesAndPlaceholderValues() {
        assertNull(ProductEvidenceMetadata.parse("Source", "https://example.org", "Permission", "2026-02-30"))
        assertNull(ProductEvidenceMetadata.parse("null", "https://example.org", "Permission", "2026-12-23"))
        assertNull(ProductEvidenceMetadata.parse("Source", "https://example.org", "Permission", "null"))
    }

}
