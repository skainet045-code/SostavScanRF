#!/usr/bin/env python3
"""Validate the offline additive catalog before Android tests/build."""
import json
import re
import sys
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
