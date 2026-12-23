# Evidence Provenance Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add trustworthy per-entry evidence metadata to the offline additive catalogue and disclose unreviewed records in the ingredient details UI.

**Architecture:** Add an `EvidenceLevel` enum and optional source metadata to `Additive`. Parse metadata defensively from the bundled JSON catalogue, mark all existing entries `NOT_REVIEWED` until real citations are researched, and display evidence status separately from the ingredient's heuristic hazard status.

**Tech Stack:** Kotlin 2.1.20, AndroidX/Jetpack Compose Material 3, org.json, JUnit 4.13.2.

**Spec:** `docs/superpowers/specs/2026-12-23-evidence-provenance-design.md`

## Global Constraints

- Keep the offline-first architecture and do not add INTERNET permission, remote APIs, analytics, or cloud OCR.
- Keep the existing Kotlin/Compose and JSON-based catalogue.
- Do not invent source names, URLs, review dates, certifications, or toxicological findings.
- Existing positional `Additive` constructor calls must continue to compile.
- Unreviewed evidence must not be described as verified.

## Review Focus

- A malformed or absent evidence level must fall back to `NOT_REVIEWED`, never a verified state.
- A verified entry with no HTTPS URL or source title must fail catalogue validation.
- A verified entry with an invalid review date must fail catalogue validation.
- An old catalogue record missing the new fields must continue to load as unreviewed.
- The evidence panel must not change the existing hazard/profile status or verdict.

---

### Task 1: Enforce evidence metadata in the bundled catalogue

**Files:**
- Modify: `app/src/test/java/ru/sostavscan/rf/data/IngredientMatcherTest.kt`
- Modify: `app/src/main/assets/additives_db.json`
- Modify: `scripts/validate_additives_db.py`

**Interfaces:**
- The JSON contract is defined in the spec.
- All current records remain `NOT_REVIEWED` with null source fields until a real review is performed.

- [ ] **Step 1: Write the failing catalogue test**

Add `catalogEntriesHaveExplicitEvidenceStateAndVerifiedEntriesHaveCitations` to `IngredientMatcherTest`. It must iterate every JSON record, require `evidenceLevel` to be one of `NOT_REVIEWED`, `VERIFIED_PRIMARY`, or `VERIFIED_SECONDARY`, and for each verified entry require a non-blank `evidenceSource`, an HTTPS `evidenceUrl`, and a valid `YYYY-MM-DD` `reviewedAt`. Require all existing rows to contain the `evidenceLevel` key.

- [ ] **Step 2: Run the test and confirm it fails for missing evidenceLevel**

Run: `./gradlew :app:testDebugUnitTest`
Expected: FAIL at the first current catalogue row because `evidenceLevel` is absent.

- [ ] **Step 3: Extend `scripts/validate_additives_db.py` with provenance rules**

Require one of the three evidence levels. For `NOT_REVIEWED`, require source title, URL and date to be JSON null. For verified entries, require a non-empty source title, HTTPS URL with a host, and a real ISO date. Invalid levels or incomplete citations must add a validation error.

- [ ] **Step 4: Add truthful default metadata to every existing JSON row**

Add `"evidenceLevel": "NOT_REVIEWED"`, `"evidenceSource": null`, `"evidenceUrl": null`, and `"reviewedAt": null` to each catalogue object. Do not infer or fill citations.

- [ ] **Step 5: Run unit tests**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS, including the new catalogue-wide validation.

- [ ] **Step 6: Commit**

Commit message: `Mark catalogue evidence state explicitly`.

---

### Task 2: Parse typed evidence provenance

**Files:**
- Modify: `app/src/main/java/ru/sostavscan/rf/data/Models.kt`
- Modify: `app/src/main/java/ru/sostavscan/rf/data/AdditiveRepository.kt`
- Modify: `app/src/test/java/ru/sostavscan/rf/data/IngredientMatcherTest.kt`

**Interfaces:**
- Add `enum class EvidenceLevel { NOT_REVIEWED, VERIFIED_PRIMARY, VERIFIED_SECONDARY }`.
- Append to `Additive` defaulted fields: `evidenceLevel: EvidenceLevel = EvidenceLevel.NOT_REVIEWED`, `evidenceSource: String? = null`, `evidenceUrl: String? = null`, `reviewedAt: String? = null`.
- Repository maps unknown/missing levels to `NOT_REVIEWED`; optional strings normalize blank and JSON null to null.

- [ ] **Step 1: Write the failing model/repository contract test**

Add tests for the enum values and constructor defaults. Extend catalogue validation to require that the JSON values for unreviewed records are null and ensure verified rows carry complete citations.

- [ ] **Step 2: Run the targeted test and confirm the new type/default contract is missing**

Run: `./gradlew :app:testDebugUnitTest`
Expected: FAIL to compile because `EvidenceLevel` and the new `Additive` fields do not yet exist.

- [ ] **Step 3: Implement the enum and appended default fields**

Keep the fields at the end of the data class so existing positional constructors remain source-compatible.

- [ ] **Step 4: Implement defensive JSON parsing**

Parse the enum with a safe fallback to `NOT_REVIEWED`. Do not permit an invalid string to become a verified status. Convert JSON null, absent and blank source values to Kotlin null.

- [ ] **Step 5: Run unit tests**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS without changing matcher or profile semantics.

- [ ] **Step 6: Commit**

Commit message: `Add typed evidence provenance to additive records`.

---

### Task 3: Surface provenance in ingredient details

**Files:**
- Modify: `app/src/main/java/ru/sostavscan/rf/ui/SostavScanApp.kt`

**Interfaces:**
- Consume the evidence fields from `Additive`.
- Keep `StatusBadge(hazardToStatus(additive.hazard))` and all current profile evaluations unchanged.

- [ ] **Step 1: Add a focused test for evidence labels if a pure presentation mapper can be extracted without Android UI dependencies**

The mapper should return the exact Russian label for each `EvidenceLevel`; verify the unreviewed branch.

- [ ] **Step 2: Run the new test and confirm it fails before implementation**

Run: `./gradlew :app:testDebugUnitTest`
Expected: FAIL because the evidence label mapper does not exist.

- [ ] **Step 3: Implement the evidence section in `AdditiveDetails`**

Show the evidence label for all three levels. For verified entries show source title, URL and review date. For unreviewed entries show that no source is attached and this information is only a reference; advise the user to verify primary documentation/manufacturer labeling.

- [ ] **Step 4: Run required verification**

Run: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`
Expected: BUILD SUCCESSFUL, all unit tests pass, lint completes.

- [ ] **Step 5: Commit**

Commit message: `Show catalogue evidence status in ingredient details`.

---

## Final verification

- [ ] Confirm catalogue schema and no duplicate IDs/codes.
- [ ] Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`.
- [ ] Confirm the final APK requests no INTERNET permission via the existing Android CI workflow.
- [ ] Review the entire PR diff for false claims, backwards compatibility, and changes to unrelated matcher/profile behavior.
- [ ] Keep the PR draft until CI passes. Do not merge.
