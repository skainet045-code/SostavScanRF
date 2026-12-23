#!/usr/bin/env python3
"""Validate the offline additive catalog before Android tests/build."""
import json
import re
import sys
from datetime import date
from urllib.parse import urlparse
from pathlib import Path

catalog = Path("app/src/main/assets/additives_db.json")
try:
    records = json.loads(catalog.read_text(encoding="utf-8"))
except Exception as exc:
    print(f"ERROR: cannot parse {catalog}: {exc}")
    sys.exit(1)

errors = []
if not isinstance(records, list) or not records:
    print("ERROR: catalog must be a non-empty JSON array")
    sys.exit(1)

seen_ids = set()
seen_codes = set()
seen_aliases = {}
required_text = ("id", "name", "category", "description", "purpose")
boolean_fields = ("kidsSafe", "isHalal", "isVegan", "hasSugar", "isAllergen", "isHaram")
valid_hazards = {"LOW", "MEDIUM", "HIGH", "UNKNOWN"}
valid_evidence_levels = {"NOT_REVIEWED", "VERIFIED_PRIMARY", "VERIFIED_SECONDARY"}
evidence_fields = ("evidenceSource", "evidenceUrl", "reviewedAt")
required_child_warning_codes = {"E102", "E104", "E110", "E122", "E124", "E129"}
catalog_child_warning_codes = set()
code_pattern = re.compile(r"^E\d{3,4}[A-Z]?$", re.IGNORECASE)

for index, item in enumerate(records):
    where = f"record[{index}]"
    if not isinstance(item, dict):
        errors.append(f"{where}: expected object")
        continue
    for field in required_text:
        value = item.get(field)
        if not isinstance(value, str) or not value.strip():
            errors.append(f"{where}.{field}: must be a non-empty string")

    code = item.get("code", "")
    if not isinstance(code, str):
        errors.append(f"{where}.code: must be a string (empty is allowed for ordinary ingredients)")
    elif code.strip():
        normalized_code = code.strip().upper()
        if not code_pattern.fullmatch(normalized_code):
            errors.append(f"{where}.code: invalid E-code format {code!r}")
        if normalized_code in seen_codes:
            errors.append(f"{where}.code: duplicate {normalized_code}")
        seen_codes.add(normalized_code)

    item_id = item.get("id")
    if isinstance(item_id, str) and item_id:
        normalized_id = item_id.strip().upper()
        if normalized_id in seen_ids:
            errors.append(f"{where}.id: duplicate {item_id}")
        seen_ids.add(normalized_id)

    synonyms = item.get("synonyms")
    if not isinstance(synonyms, list) or any(not isinstance(value, str) or not value.strip() for value in synonyms):
        errors.append(f"{where}.synonyms: must be an array of non-empty strings")
        synonyms = synonyms if isinstance(synonyms, list) else []

    # Prevent a name or synonym from silently matching multiple catalog entries.
    for alias in [item.get("name", ""), *synonyms]:
        if not isinstance(alias, str) or not alias.strip():
            continue
        normalized_alias = re.sub(
            r"[^A-ZА-Я0-9]+", " ",
            alias.upper().replace("Ё", "Е")
        ).strip()
        if not normalized_alias:
            continue
        previous = seen_aliases.get(normalized_alias)
        if previous is not None and previous != item_id:
            errors.append(
                f"{where}.name/synonyms: alias {alias!r} also belongs to {previous}"
            )
        else:
            seen_aliases[normalized_alias] = item_id

    hazard = item.get("hazard")
    if not isinstance(hazard, str) or hazard.strip().upper() not in valid_hazards:
        errors.append(f"{where}.hazard: expected one of {sorted(valid_hazards)}, got {hazard!r}")

    evidence_level = item.get("evidenceLevel")
    if not isinstance(evidence_level, str) or evidence_level not in valid_evidence_levels:
        errors.append(f"{where}.evidenceLevel: expected one of {sorted(valid_evidence_levels)}, got {evidence_level!r}")
    elif evidence_level == "NOT_REVIEWED":
        for field in evidence_fields:
            if field not in item:
                errors.append(f"{where}.{field}: key is required (use null until reviewed)")
            elif item[field] is not None:
                errors.append(f"{where}.{field}: must be null while evidenceLevel is NOT_REVIEWED")
    else:
        source = item.get("evidenceSource")
        if not isinstance(source, str) or not source.strip() or source.strip().lower() == "null":
            errors.append(f"{where}.evidenceSource: verified entries require a source title")
        evidence_url = item.get("evidenceUrl")
        valid_evidence_url = False
        try:
            parsed_url = urlparse(evidence_url) if isinstance(evidence_url, str) else None
            if parsed_url is not None and parsed_url.scheme.lower() == "https" and parsed_url.hostname:
                # Accessing .port forces urllib to reject malformed port values.
                _ = parsed_url.port
                valid_evidence_url = True
        except ValueError:
            valid_evidence_url = False
        if not valid_evidence_url:
            errors.append(f"{where}.evidenceUrl: verified entries require a valid HTTPS URL with a host")
        reviewed_at = item.get("reviewedAt")
        try:
            parsed_date = date.fromisoformat(reviewed_at) if isinstance(reviewed_at, str) else None
        except ValueError:
            parsed_date = None
        if parsed_date is None or parsed_date.isoformat() != reviewed_at:
            errors.append(f"{where}.reviewedAt: verified entries require a real YYYY-MM-DD date")

    for field in boolean_fields:
        if not isinstance(item.get(field), bool):
            errors.append(f"{where}.{field}: must be boolean")

    if item.get("kidsSafe") is False:
        normalized_code = code.strip().upper() if isinstance(code, str) else ""
        if normalized_code not in required_child_warning_codes:
            errors.append(
                f"{where}.kidsSafe: only the six EAEU child-label warning dyes may be false; got {normalized_code or 'no E-code'}"
            )
        catalog_child_warning_codes.add(normalized_code)

missing_child_codes = required_child_warning_codes - catalog_child_warning_codes
if missing_child_codes:
    errors.append(f"catalog missing child-label warning flags for: {sorted(missing_child_codes)}")


# Product catalogue is intentionally allowed to be empty until sourced records are reviewed.
product_catalog = Path("app/src/main/assets/products_db.json")
try:
    products = json.loads(product_catalog.read_text(encoding="utf-8"))
    if not isinstance(products, list):
        errors.append("products_db.json: expected a JSON array")
    else:
        seen_gtins = set()
        numeric_fields = (
            "energyKcal", "fatGrams", "saturatedFatGrams", "carbohydrateGrams",
            "sugarsGrams", "fiberGrams", "proteinGrams", "saltGrams"
        )
        for index, product in enumerate(products):
            where = f"products_db.json[{index}]"
            if not isinstance(product, dict):
                errors.append(f"{where}: expected object")
                continue
            gtin = product.get("gtin")
            if not isinstance(gtin, str) or not gtin.isascii() or not gtin.isdigit() or len(gtin) not in {8, 12, 13, 14}:
                errors.append(f"{where}.gtin: expected an 8/12/13/14 digit ASCII GTIN")
            else:
                payload = gtin[:-1]
                checksum = sum(
                    int(digit) * (3 if offset % 2 == 0 else 1)
                    for offset, digit in enumerate(reversed(payload))
                )
                expected = (10 - checksum % 10) % 10
                if int(gtin[-1]) != expected:
                    errors.append(f"{where}.gtin: invalid GS1 check digit")
                if gtin in seen_gtins:
                    errors.append(f"{where}.gtin: duplicate {gtin}")
                seen_gtins.add(gtin)
            if not isinstance(product.get("name"), str) or not product["name"].strip():
                errors.append(f"{where}.name: must be a non-empty string")
            if product.get("servingBasis", "100 g") not in {"100 g", "100 ml"}:
                errors.append(f"{where}.servingBasis: expected '100 g' or '100 ml'")
            for field in numeric_fields:
                value = product.get(field)
                if value is not None and (
                    isinstance(value, bool) or not isinstance(value, (int, float))
                    or value < 0 or value == float("inf") or value != value
                ):
                    errors.append(f"{where}.{field}: must be null or a finite non-negative number")
            provenance = (product.get("sourceName"), product.get("sourceUrl"), product.get("sourceLicense"), product.get("reviewedAt"))
            if any(value is not None for value in provenance):
                source, source_url, license_name, reviewed = provenance
                if not isinstance(source, str) or not source.strip():
                    errors.append(f"{where}.sourceName: source metadata must be complete")
                if not isinstance(license_name, str) or not license_name.strip() or license_name.strip().lower() == "null":
                    errors.append(f"{where}.sourceLicense: source metadata requires usage-rights/license information")
                try:
                    parsed = urlparse(source_url) if isinstance(source_url, str) else None
                    valid_url = parsed is not None and parsed.scheme.lower() == "https" and bool(parsed.hostname)
                    if valid_url:
                        _ = parsed.port
                except ValueError:
                    valid_url = False
                if not valid_url:
                    errors.append(f"{where}.sourceUrl: source metadata requires a valid HTTPS URL")
                try:
                    parsed_reviewed = date.fromisoformat(reviewed) if isinstance(reviewed, str) else None
                except ValueError:
                    parsed_reviewed = None
                if parsed_reviewed is None or parsed_reviewed.isoformat() != reviewed:
                    errors.append(f"{where}.reviewedAt: source metadata requires YYYY-MM-DD")
except Exception as exc:
    errors.append(f"cannot parse {product_catalog}: {exc}")

if errors:
    print(f"Catalog validation failed: {len(errors)} issue(s)")
    for error in errors:
        print(f" - {error}")
    sys.exit(1)

print(
    f"Catalog OK: {len(records)} records, "
    f"{len(seen_codes)} unique E-codes, "
    f"{len(records) - len(seen_codes)} entries without an E-code."
)
