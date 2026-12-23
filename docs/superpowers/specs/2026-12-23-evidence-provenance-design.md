# Evidence provenance for the additive catalogue

## Intent
Make the catalogue's epistemic status visible. A person scanning a label must be able to distinguish an ingredient entry that is merely present in the local database from one that has been checked against an identified source. The application must not imply that a hazard rating, halal/vegan flag, or regulatory statement has been verified when no source and review date are attached.

## Goals
- Every catalogue entry has an explicit evidence level.
- The app can retain a source title, source URL, and date of review for each entry.
- Existing entries without provenance are explicitly marked `NOT_REVIEWED`.
- Ingredient detail UI explains the meaning of that status in plain Russian.
- A future verified entry must include a source and ISO date; invalid or partial metadata must not silently become verified.
- The schema remains backwards compatible for entries and call sites that omit optional evidence fields.

## Non-goals
- This change does not research or certify all 188 entries.
- It does not turn the existing LOW/MEDIUM/HIGH heuristic into a toxicological assessment.
- It does not certify halal, kosher, vegan, allergen-free, or medical suitability.
- It does not add network access, remote content, analytics, or new runtime dependencies.
- It does not invent sources or review dates.

## Approaches considered
1. **Per-record provenance metadata (selected).** Store evidence level and optional source metadata with each catalogue entry. This is precise, offline-readable, backwards compatible, and can be populated incrementally. Its limitation is that records remain unreviewed until a researcher adds real sources.
2. **One global disclaimer for the whole catalogue.** Cheap to implement, but hides which entries have actually been checked and cannot support incremental review. Rejected.
3. **Infer confidence from the existing hazard field or ask an AI model to score it.** This conflates a heuristic with evidence and risks false authority. Rejected.

## Data contract
- `evidenceLevel`: `VERIFIED_PRIMARY`, `VERIFIED_SECONDARY`, or `NOT_REVIEWED`.
- `evidenceSource`: source/document title; optional unless the evidence level is verified.
- `evidenceUrl`: HTTPS URL; optional unless the evidence level is verified.
- `reviewedAt`: ISO calendar date (`YYYY-MM-DD`); optional unless the evidence level is verified.
- Any absent, blank, or unknown evidence level parses as `NOT_REVIEWED`.
- Verified evidence levels require a non-blank source, an HTTPS URL, and a valid ISO date. Never silently upgrade an incomplete record.

## UI behavior
The additive details panel shows a separate evidence section:
- `NOT_REVIEWED`: “Источник не проверен”; explain that the catalogue entry has no attached source and is informational only.
- `VERIFIED_PRIMARY`: “Проверено по первичному источнику” and show source/date.
- `VERIFIED_SECONDARY`: “Проверено по вторичному источнику” and show source/date.
The evidence status is separate from the hazard and profile verdicts.

## Constraints
- Offline-first architecture remains intact.
- No INTERNET permission or network SDK.
- Keep Kotlin/Compose and the existing JSON catalogue.
- Preserve existing constructor call sites with safe defaults.
- Do not claim the entire database is reviewed.

## Success criteria
- Unit tests reject missing/unknown evidence levels and incomplete verified entries.
- Every current catalogue record has an explicit `NOT_REVIEWED` state and no fabricated citation.
- Repository parsing and detail UI handle optional evidence safely.
- Required Android debug build, unit tests, lint, and the APK no-network-permission check pass.
