package ru.sostavscan.rf.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IngredientMatcherTest {
    private val sample = listOf(
        Additive("e621", "E621", "Глутамат натрия", listOf("глутамат", "мононатриевый глутамат", "msg"), "Усилитель вкуса", "MEDIUM", "Описание", "Усиливает умами", true, true, true, false, false),
        Additive("e250", "E250", "Нитрит натрия", listOf("нитрит натрия", "натрия нитрит"), "Консервант", "HIGH", "Описание", "Консервант", true, false, true, false, false),
        Additive("e120", "E120", "Кармин", listOf("кошениль", "карминовая кислота"), "Краситель", "MEDIUM", "Описание", "Краситель", true, false, false, false, false),
        Additive("sugar", "", "Сахар", listOf("сахароза", "тростниковый сахар"), "Сахара", "LOW", "Описание", "Подсластитель", false, true, true, true, false)
    )
    private val matcher = IngredientMatcher(sample)

    @Test fun recognizesOcrConfusableCharactersInsideECode() {
        assertEquals("e621", matcher.findMatches("Еб21", ControlProfile()).single().additive.id)
    }

    @Test fun recognizesCyrillicZeAsThreeInECode() {
        val e330 = sample.first().copy(id = "e330", code = "E330", name = "Лимонная кислота")
        assertEquals("e330", IngredientMatcher(listOf(e330)).findMatches("EЗ30", ControlProfile()).single().additive.id)
    }

    @Test fun validatesEntireBundledCatalogSchemaAndUniqueIdentifiers() {
        val json = org.json.JSONArray(java.io.File("src/main/assets/additives_db.json").readText(Charsets.UTF_8))
        val ids = mutableSetOf<String>()
        val codes = mutableSetOf<String>()
        for (index in 0 until json.length()) {
            val item = json.getJSONObject(index)
            for (field in listOf("id", "name", "category", "description", "purpose", "hazard"))
                assertTrue("record $index missing $field", item.optString(field).isNotBlank())
            assertTrue("duplicate id", ids.add(item.getString("id")))
            val code = item.optString("code")
            if (code.isNotBlank()) assertTrue("duplicate code $code", codes.add(code.uppercase()))
            assertTrue(item.getJSONArray("synonyms").length() >= 0)
            for (field in listOf("kidsSafe", "isHalal", "isVegan", "hasSugar", "isAllergen", "isHaram"))
                assertTrue("record $index $field must be boolean", item.get(field) is Boolean)
        }
        assertTrue("catalog must contain at least 180 records", json.length() >= 180)
    }

    @Test fun databaseEntriesActivateHalalKidsSugarAndAllergenProfiles() {
        val source = org.json.JSONArray(java.io.File("src/main/assets/additives_db.json").readText(Charsets.UTF_8))
        val records = (0 until source.length()).map { i ->
            val x = source.getJSONObject(i)
            val synonyms = x.getJSONArray("synonyms")
            Additive(x.getString("id"), x.optString("code"), x.getString("name"),
                (0 until synonyms.length()).map { synonyms.getString(it) }, x.getString("category"),
                x.getString("hazard"), x.getString("description"), x.getString("purpose"),
                x.getBoolean("kidsSafe"), x.getBoolean("isHalal"), x.getBoolean("isVegan"),
                x.getBoolean("hasSugar"), x.getBoolean("isAllergen"))
        }
        val realMatcher = IngredientMatcher(records)
        assertEquals(MatchStatus.CAUTION, realMatcher.findMatches("E120", ControlProfile(halalControl = true)).single().status)
        assertTrue(realMatcher.findMatches("E102", ControlProfile(kidsControl = true)).single().warning!!.contains("маркировке"))
        assertEquals(MatchStatus.AVOID, realMatcher.findMatches("сахар", ControlProfile(noAddedSugar = true)).first().status)
        assertTrue(realMatcher.findMatches("сухое молоко", ControlProfile(allergenControl = true)).any { it.status == MatchStatus.AVOID })
    }

    @Test fun findsLatinECode() {
        assertEquals("e621", matcher.findMatches("Состав: E621", ControlProfile()).single().additive.id)
    }

    @Test fun findsCyrillicECodeAndSeparators() {
        assertEquals("e621", matcher.findMatches("усилитель вкуса Е-621", ControlProfile()).single().additive.id)
        assertEquals("e621", matcher.findMatches("усилитель вкуса Е 621", ControlProfile()).single().additive.id)
    }

    @Test fun findsRussianSynonyms() {
        assertEquals("e621", matcher.findMatches("Содержит глутамат натрия.", ControlProfile()).single().additive.id)
        assertEquals("e120", matcher.findMatches("краситель кошениль", ControlProfile()).single().additive.id)
    }

    @Test fun kidsProfileShowsCautionWithoutCallingItUnsafe() {
        val childCaution = sample.first().copy(id = "child-caution", code = "E777", hazard = "LOW", kidsSafe = false)
        val found = IngredientMatcher(listOf(childCaution)).findMatches("E777", ControlProfile(kidsControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status)
        assertTrue(found.warning!!.contains("маркировке"))
    }

    @Test fun kidsProfileDoesNotFlagOrdinaryMediumAdditivesWithoutChildWarning() {
        val found = matcher.findMatches("E621", ControlProfile(kidsControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status)
        assertEquals(null, found.warning)
        assertTrue(found.reason!!.contains("осторожности"))
    }

    @Test fun nitriteIsNotMistakenForMandatoryChildLabelWarning() {
        val found = matcher.findMatches("E250", ControlProfile(kidsControl = true)).single()
        assertEquals(MatchStatus.AVOID, found.status)
        assertEquals(null, found.warning)
        assertTrue(found.reason!!.contains("повышенный уровень риска"))
        assertEquals(false, found.profileConflict)
    }

    @Test fun halalProfileFlagsPorkAsDefiniteForbiddenIngredient() {
        val pork = Additive("pork", "", "Свинина", listOf("свиное мясо", "свиной жир", "бекон"), "Мясо", "LOW", "Описание", "Ингредиент", true, false, false, false, false, true)
        val found = IngredientMatcher(listOf(pork)).findMatches("Состав: свинина, соль", ControlProfile(halalControl = true)).single()
        assertEquals(MatchStatus.AVOID, found.status)
        assertTrue(found.reason!!.contains("не являются халяль"))
        assertTrue(found.profileConflict)
    }

    @Test fun halalProfileFlagsUnverifiedOriginWithoutClaimingItIsForbidden() {
        val lowRiskCarmine = sample[2].copy(hazard = "LOW")
        val found = IngredientMatcher(listOf(lowRiskCarmine))
            .findMatches("E120", ControlProfile(halalControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status)
        assertTrue(found.reason!!.contains("не подтверждён"))
        assertTrue(found.profileConflict)
    }

    @Test fun veganProfileMarksAnimalOrUnverifiedOriginAsCautionNotDefiniteBan() {
        val lowRiskAnimalOrigin = sample[2].copy(hazard = "LOW")
        val found = IngredientMatcher(listOf(lowRiskAnimalOrigin))
            .findMatches("E120", ControlProfile(veganControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status)
        assertTrue(found.reason!!.contains("Веганский статус не подтверждён"))
        assertTrue(found.profileConflict)
    }

    @Test fun veganProfileDoesNotFlagPlantBasedIngredients() {
        val found = matcher.findMatches("E621", ControlProfile(veganControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status) // Base MEDIUM hazard remains; vegan profile adds no conflict.
        assertTrue(found.reason!!.contains("осторожности"))
        assertEquals(false, found.profileConflict)
    }

    @Test fun sugarIsNotGeneralFoodSafetyHazardWithoutSugarProfile() {
        val found = matcher.findMatches("сахароза", ControlProfile()).single()
        assertEquals(MatchStatus.SAFE, found.status)
        assertEquals(null, found.reason)
    }

    @Test fun childLabelWarningDoesNotBecomeGeneralAvoidVerdict() {
        val dye = Additive("e102", "E102", "Тартразин", emptyList(), "Краситель", "MEDIUM", "Предупреждение маркировки", "Краситель", false, true, true, false, false)
        val found = IngredientMatcher(listOf(dye)).findMatches("E102", ControlProfile(kidsControl = true)).single()
        assertEquals(MatchStatus.CAUTION, found.status)
        assertTrue(found.warning!!.contains("маркировке"))
    }

    @Test fun lactoseIntoleranceIsNotClassifiedAsMilkProteinAllergy() {
        val lactose = Additive("lactose", "", "Лактоза", listOf("молочный сахар"), "Углевод", "LOW", "Описание", "Молочный сахар", true, true, true, false, false)
        val found = IngredientMatcher(listOf(lactose)).findMatches("лактоза", ControlProfile(allergenControl = true)).single()
        assertEquals(MatchStatus.SAFE, found.status)
    }

    @Test fun sugarProfileMarksSugarSynonymAsAvoid() {
        val found = matcher.findMatches("сахароза", ControlProfile(noAddedSugar = true))
        assertEquals(MatchStatus.AVOID, found.single().status)
        assertTrue(found.single().reason!!.contains("сахар", ignoreCase = true))
        assertEquals(true, found.single().profileConflict)
    }

    @Test fun sugarProfileRecognizesOneCharacterOcrErrorInShortSugarWord() {
        val found = matcher.findMatches("сахарр", ControlProfile(noAddedSugar = true))
        assertEquals("sugar", found.single().additive.id)
        assertEquals(MatchStatus.AVOID, found.single().status)
    }

    @Test fun halalAndSugarWarningsAreBothPreservedWhenBothFiltersAreEnabled() {
        val found = matcher.findMatches("E120 сахароза", ControlProfile(halalControl = true, noAddedSugar = true))
        val sugarAndCarmine = found.associateBy { it.additive.id }
        assertTrue(sugarAndCarmine.getValue("e120").reason!!.contains("Халяль"))
        assertEquals(MatchStatus.AVOID, sugarAndCarmine.getValue("sugar").status)
    }


    @Test fun handlesSmallOcrTyposInRussianNames() {
        assertEquals("e621", matcher.findMatches("содержит глутамат натриа", ControlProfile()).single().additive.id)
    }

    @Test fun handlesLineBreaksAndHyphenatedIngredientNames() {
        assertEquals("e621", matcher.findMatches("Содержит\nглутамат натрия.", ControlProfile()).single().additive.id)
        assertEquals("e250", matcher.findMatches("содержит нитрит-натрия", ControlProfile()).single().additive.id)
        assertEquals("e250", matcher.findMatches("содержит нитрит\nнатрия", ControlProfile()).single().additive.id)
    }

    @Test fun joinsWordsHyphenatedAtPrintedLineEnd() {
        assertEquals(
            "e621",
            matcher.findMatches("Содержит глута-\nмат натрия", ControlProfile()).single().additive.id
        )
    }

    @Test fun fuzzyMultiWordAliasMustStayAdjacentAndInOrder() {
        val separated = matcher.findMatches("натрия, ароматизатор, нитрит", ControlProfile())
        assertTrue(separated.none { it.additive.id == "e250" })
        val reversed = matcher.findMatches("натрия нитрит", ControlProfile())
        assertEquals("e250", reversed.single().additive.id)
    }

    @Test fun doesNotAllowMultipleTyposAcrossOneMultiWordAlias() {
        val additive = Additive(
            "benzoate", "", "Бензоат натрия", listOf("бензоат натрия"),
            "Консервант", "LOW", "Описание", "Консервант", true, true, true, false, false
        )
        val strictMatcher = IngredientMatcher(listOf(additive))
        assertTrue(strictMatcher.findMatches("бензоад натриа", ControlProfile()).isEmpty())
    }

    @Test fun searchNormalizesCyrillicEAndCodeSeparators() {
        assertEquals("e621", matcher.search("Е-621").single().id)
        assertEquals("e621", matcher.search("e 621").single().id)
        assertEquals("e621", matcher.search("состав E-621").single().id)
    }

    @Test fun recognizesOcrSeparatedLetterSuffixInECode() {
        val special = Additive("e150a", "E150a", "Сахарный колер I", emptyList(), "Краситель", "LOW", "Описание", "Краситель", true, true, true, false, false)
        val specialMatcher = IngredientMatcher(listOf(special))
        assertEquals("e150a", specialMatcher.findMatches("краситель Е 150 А", ControlProfile()).single().additive.id)
        assertEquals("e150a", specialMatcher.findMatches("краситель E 150 A", ControlProfile()).single().additive.id)
        assertEquals("e150a", specialMatcher.search("E-150 A").single().id)
        assertEquals("e150a", specialMatcher.search("Е-150 А").single().id)
    }

    @Test fun recognizesECodeSplitAcrossOcrLines() {
        assertEquals("e621", matcher.findMatches("усилитель вкуса E\n621", ControlProfile()).single().additive.id)
        assertEquals("e621", matcher.findMatches("усилитель вкуса Е-\n621", ControlProfile()).single().additive.id)
    }

    @Test fun doesNotMatchLongerNumbersAsECode() {
        assertTrue(matcher.findMatches("маркировка E6210", ControlProfile()).isEmpty())
    }

    @Test fun normalizesCyrillicAndLatinLetters() {
        assertEquals(matcher.normalize("Е-621"), matcher.normalize("E 621"))
    }
    @Test fun unknownHazardIsNotMarkedSafe() {
        val unknown = sample.first().copy(hazard = "UNKNOWN")
        val result = IngredientMatcher(listOf(unknown)).findMatches("E621", ControlProfile()).single()
        assertEquals(MatchStatus.CAUTION, result.status)
        assertTrue(result.reason!!.contains("Недостаточно данных"))
    }

    @Test fun invalidHazardIsNotMarkedSafe() {
        val invalid = sample.first().copy(hazard = "UNVERIFIED")
        val result = IngredientMatcher(listOf(invalid)).findMatches("E621", ControlProfile()).single()
        assertEquals(MatchStatus.CAUTION, result.status)
        assertTrue(result.reason!!.contains("Недостаточно данных"))
    }


    @Test fun reportsHowEachIngredientMatchWasFound() {
        assertEquals(MatchConfidence.EXACT_CODE, matcher.findMatches("E621").single().confidence)
        assertEquals(MatchConfidence.EXACT_NAME, matcher.findMatches("Нитрит натрия", ControlProfile()).firstOrNull {
            it.additive.id == "e250"
        }?.confidence)
        assertEquals(MatchConfidence.SYNONYM, matcher.findMatches("кошениль", ControlProfile()).single().confidence)

        val noSynonyms = sample[1].copy(synonyms = emptyList())
        val fuzzyMatcher = IngredientMatcher(listOf(noSynonyms))
        assertEquals(MatchConfidence.FUZZY, fuzzyMatcher.findMatches("нитрит натриа").single().confidence)
    }


    @Test fun catalogEntriesHaveExplicitEvidenceStateAndVerifiedEntriesHaveCitations() {
        val source = org.json.JSONArray(java.io.File("src/main/assets/additives_db.json").readText(Charsets.UTF_8))
        val allowedLevels = setOf("NOT_REVIEWED", "VERIFIED_PRIMARY", "VERIFIED_SECONDARY")
        for (index in 0 until source.length()) {
            val item = source.getJSONObject(index)
            assertTrue("record $index missing evidenceLevel", item.has("evidenceLevel"))
            val level = item.optString("evidenceLevel")
            assertTrue("record $index has unknown evidence level: $level", level in allowedLevels)
            if (level == "NOT_REVIEWED") {
                assertTrue("unreviewed record $index must not claim a source", item.isNull("evidenceSource"))
                assertTrue("unreviewed record $index must not claim a URL", item.isNull("evidenceUrl"))
                assertTrue("unreviewed record $index must not claim a review date", item.isNull("reviewedAt"))
            } else {
                assertTrue("verified record $index needs a source title", item.optString("evidenceSource").isNotBlank())
                assertTrue("verified record $index needs HTTPS URL", item.optString("evidenceUrl").startsWith("https://"))
                val date = item.optString("reviewedAt")
                assertTrue("verified record $index needs ISO date", runCatching {
                    java.time.LocalDate.parse(date)
                }.isSuccess)
            }
        }
    }


    @Test fun evidenceLevelAcceptsOnlyCompleteHttpsCitationsWithRealIsoDates() {
        assertEquals(
            EvidenceLevel.VERIFIED_PRIMARY,
            EvidenceLevel.fromMetadata(
                "VERIFIED_PRIMARY",
                "Официальная спецификация",
                "https://example.org/specification",
                "2026-12-23"
            )
        )
        assertEquals(
            EvidenceLevel.VERIFIED_SECONDARY,
            EvidenceLevel.fromMetadata(
                "VERIFIED_SECONDARY",
                "Научный обзор",
                "https://example.org/review",
                "2025-02-28"
            )
        )
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata(null, null, null, null))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("UNKNOWN", "Источник", "https://example.org", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", null, "https://example.org", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "Источник", "http://example.org", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "Источник", "https://", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "null", "https://example.org", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "Источник", "https://:", "2026-12-23"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "Источник", "https://example.org", "2026-02-30"))
        assertEquals(EvidenceLevel.NOT_REVIEWED, EvidenceLevel.fromMetadata("VERIFIED_PRIMARY", "Источник", "https://example.org", "23.12.2026"))
    }

    @Test fun additiveDefaultsToUnreviewedEvidenceWithoutCitation() {
        val additive = sample.first()
        assertEquals(EvidenceLevel.NOT_REVIEWED, additive.evidenceLevel)
        assertEquals(null, additive.evidenceSource)
        assertEquals(null, additive.evidenceUrl)
        assertEquals(null, additive.reviewedAt)
    }

    @Test fun evidenceLevelsHaveClearRussianLabels() {
        assertEquals("Источник не проверен", EvidenceLevel.NOT_REVIEWED.labelRu)
        assertEquals("Проверено по первичному источнику", EvidenceLevel.VERIFIED_PRIMARY.labelRu)
        assertEquals("Проверено по вторичному источнику", EvidenceLevel.VERIFIED_SECONDARY.labelRu)
    }

}
