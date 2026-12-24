#!/usr/bin/env python3
"""Build a review queue from Open Food Facts JSONL or compact mobile TSV exports.

This tool NEVER writes app/src/main/assets/products_db.json. Its output is a
candidate queue; a human must compare each record with the package before
curating it into the app catalogue.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import json
import math
import sys
from pathlib import Path
from typing import Any, Iterator

OFF_SOURCE = "Open Food Facts (community-contributed product data)"
OFF_LICENSE = "ODbL-1.0 (database); DbCL-1.0 (individual contents); product images excluded"
NUTRIENTS = {
    "energy-kcal_100g": "energyKcal",
    "fat_100g": "fatGrams",
    "saturated-fat_100g": "saturatedFatGrams",
    "carbohydrates_100g": "carbohydrateGrams",
    "sugars_100g": "sugarsGrams",
    "fiber_100g": "fiberGrams",
    "proteins_100g": "proteinGrams",
    "salt_100g": "saltGrams",
}


def valid_gtin(value: Any) -> bool:
    if not isinstance(value, str) or not value.isascii() or not value.isdigit() or len(value) not in {8, 12, 13, 14}:
        return False
    checksum = sum(
        int(char) * (3 if offset % 2 == 0 else 1)
        for offset, char in enumerate(reversed(value[:-1]))
    )
    return int(value[-1]) == (10 - checksum % 10) % 10


def clean_text(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    value = " ".join(value.split())
    return value or None


def clean_tag_field(*values: Any) -> str | None:
    """Normalize OFF string or tag-array fields without fabricating values."""
    for value in values:
        if isinstance(value, str):
            cleaned = clean_text(value)
            if cleaned:
                return cleaned
        elif isinstance(value, list):
            cleaned_items = [clean_text(item) for item in value]
            cleaned_items = [item for item in cleaned_items if item]
            if cleaned_items:
                return ", ".join(cleaned_items)
    return None


def finite_nonnegative(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    try:
        number = float(value)
    except (TypeError, ValueError):
        return None
    return number if math.isfinite(number) and number >= 0 else None


def read_jsonl(path: Path) -> Iterator[dict[str, Any]]:
    opener = gzip.open if path.suffix.lower() == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as stream:
        for line_number, line in enumerate(stream, 1):
            if not line.strip():
                continue
            try:
                item = json.loads(line)
            except json.JSONDecodeError as exc:
                print(f"skip line {line_number}: invalid JSON ({exc.msg})", file=sys.stderr)
                continue
            if isinstance(item, dict):
                yield item
            else:
                print(f"skip line {line_number}: expected JSON object", file=sys.stderr)


def make_candidate(product: dict[str, Any]) -> dict[str, Any] | None:
    gtin = clean_text(product.get("code")) or clean_text(product.get("barcode"))
    name = clean_text(product.get("product_name")) or clean_text(product.get("product_name_en"))
    language = clean_text(product.get("lc"))
    ingredients = clean_text(product.get("ingredients_text"))
    ingredients_language = language if ingredients else None
    if not ingredients and language:
        ingredients = clean_text(product.get(f"ingredients_text_{language}"))
        ingredients_language = language if ingredients else None
    if not ingredients:
        ingredients = clean_text(product.get("ingredients_text_en"))
        ingredients_language = "en" if ingredients else None
    if not ingredients:
        ingredients = clean_text(product.get("ingredients_text_ru"))
        ingredients_language = "ru" if ingredients else None
    allergens = clean_tag_field(product.get("allergens"), product.get("allergens_tags"), product.get("allergens_hierarchy"))
    traces = clean_tag_field(product.get("traces"), product.get("traces_tags"), product.get("traces_hierarchy"))
    countries = product.get("countries_tags")
    if not isinstance(countries, list):
        countries = product.get("countries", [])
    if isinstance(countries, str):
        countries = [part.strip() for part in countries.split(",") if part.strip()]
    if not isinstance(countries, list):
        countries = []
    countries = [clean_text(item) for item in countries]
    countries = [item for item in countries if item]
    additives = product.get("additives_tags")
    if not isinstance(additives, list):
        additives = []
    additives = [clean_text(item) for item in additives]
    additives = [item for item in additives if item]
    # Compact mobile exports omit ingredients; keep barcode/name candidates without inventing them.
    if not valid_gtin(gtin) or not name:
        return None

    nutriments = product.get("nutriments")
    if not isinstance(nutriments, dict):
        nutriments = {}
    quantity = clean_text(product.get("quantity"))
    use_ml = bool(quantity and "ml" in quantity.lower()) and any(
        key.endswith("_100ml") for key in nutriments
    )
    nutrient_suffix = "_100ml" if use_ml else "_100g"
    nutrition = {
        target: finite_nonnegative(nutriments.get(source.removesuffix("_100g") + nutrient_suffix))
        for source, target in NUTRIENTS.items()
    }
    basis = "100 ml" if use_ml else "100 g"
    return {
        "gtin": gtin,
        "name": name,
        "brand": clean_text(product.get("brands")),
        "ingredients": ingredients,
        "ingredientsLanguage": ingredients_language,
        "allergens": allergens,
        "traces": traces,
        "countries": countries,
        "additives": additives,
        "productLanguage": language,
        "servingBasis": basis,
        **nutrition,
        "sourceName": OFF_SOURCE,
        "sourceUrl": f"https://world.openfoodfacts.org/product/{gtin}",
        "sourceLicense": OFF_LICENSE,
        "reviewedAt": None,
        "candidateStatus": "CANDIDATE_REQUIRES_PACKAGE_REVIEW",
        "reviewChecklist": [
            "Compare GTIN and product identity with the physical package",
            "Transcribe ingredients and allergen emphasis from the package",
            "Compare nutrition values and serving basis with the package",
            "Confirm data reuse terms and attribution for the distributed dataset",
            "Set reviewedAt only after a human review; never use import date as review date",
        ],
        "offLastModifiedT": product.get("last_modified_t") if isinstance(product.get("last_modified_t"), int) else None,
        "quantity": clean_text(product.get("quantity")),
        "nutriScore": clean_text(product.get("nutriscore_grade")),
        "novaGroup": clean_text(product.get("nova_group")),
        "ecoScore": clean_text(product.get("ecoscore_grade")),
    }


def read_mobile_tsv(path: Path) -> Iterator[dict[str, Any]]:
    """Read the compact OFF mobile export (gzip TSV with a header row)."""
    opener = gzip.open if path.suffix.lower() == ".gz" else open
    with opener(path, "rt", encoding="utf-8", newline="") as stream:
        reader = csv.DictReader(stream, delimiter="\t")
        if not reader.fieldnames or not ({"code", "barcode"} & set(reader.fieldnames)):
            raise ValueError("mobile TSV must have a code or barcode column")
        yield from reader


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path, help="Open Food Facts JSONL or JSONL.GZ dump")
    parser.add_argument("--output", type=Path, default=Path("build/off_product_candidates.json"))
    parser.add_argument("--format", choices=("auto", "jsonl", "mobile-tsv"), default="auto",
                        help="Input format; auto detects .tsv/.tsv.gz, otherwise JSONL")
    parser.add_argument("--limit", type=int, default=0, help="Optional maximum number of accepted candidates; 0 means unlimited")
    args = parser.parse_args()
    if not args.input.is_file():
        parser.error(f"input file does not exist: {args.input}")
    if args.limit < 0:
        parser.error("--limit cannot be negative")

    input_format = args.format
    if input_format == "auto":
        input_format = "mobile-tsv" if ".tsv" in args.input.name.lower() else "jsonl"
    try:
        products = read_mobile_tsv(args.input) if input_format == "mobile-tsv" else read_jsonl(args.input)
        candidates: dict[str, dict[str, Any]] = {}
        seen = 0
        for product in products:
            seen += 1
            candidate = make_candidate(product)
            if candidate is None:
                continue
            candidates.setdefault(candidate["gtin"], candidate)
            if args.limit and len(candidates) >= args.limit:
                break
    except (OSError, UnicodeError, csv.Error, ValueError) as exc:
        parser.error(f"cannot read input: {exc}")

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(list(candidates.values()), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Read {seen} rows; wrote {len(candidates)} unique candidates to {args.output}")
    print("IMPORTANT: candidates are not verified and were NOT added to the Android app catalogue.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
