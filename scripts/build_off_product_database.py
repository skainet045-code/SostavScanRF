#!/usr/bin/env python3
"""Build a streaming SQLite international product-details database from OFF JSONL.

This is a separate, optional dataset build. It is not bundled into the Android APK:
the full international export is large, community-contributed, and requires
ODbL/DbCL attribution and share-alike review before redistribution.
"""
from __future__ import annotations

import argparse
import json
import sqlite3
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from import_off_candidates import make_candidate, read_jsonl

SCHEMA_VERSION = "1"
COLUMNS = (
    "gtin", "name", "brand", "ingredients", "ingredients_language",
    "allergens", "traces", "countries_json", "additives_json",
    "product_language", "quantity", "serving_basis", "energy_kcal",
    "fat_grams", "saturated_fat_grams", "carbohydrate_grams",
    "sugars_grams", "fiber_grams", "protein_grams", "salt_grams",
    "nutri_score", "nova_group", "eco_score", "off_last_modified_t",
)


def build_database(source: Path, output: Path, batch_size: int = 1000) -> tuple[int, int]:
    if batch_size < 1:
        raise ValueError("batch_size must be positive")
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        output.unlink()
    db = sqlite3.connect(output)
    read = inserted = 0
    placeholders = ",".join("?" for _ in COLUMNS)
    insert_sql = f"INSERT OR IGNORE INTO product_details ({','.join(COLUMNS)}) VALUES ({placeholders})"
    try:
        db.execute("PRAGMA journal_mode=OFF")
        db.execute("PRAGMA synchronous=OFF")
        db.execute("""
            CREATE TABLE product_details (
                gtin TEXT PRIMARY KEY, name TEXT NOT NULL, brand TEXT,
                ingredients TEXT, ingredients_language TEXT, allergens TEXT,
                traces TEXT, countries_json TEXT NOT NULL, additives_json TEXT NOT NULL,
                product_language TEXT, quantity TEXT, serving_basis TEXT NOT NULL,
                energy_kcal REAL, fat_grams REAL, saturated_fat_grams REAL,
                carbohydrate_grams REAL, sugars_grams REAL, fiber_grams REAL,
                protein_grams REAL, salt_grams REAL, nutri_score TEXT,
                nova_group TEXT, eco_score TEXT, off_last_modified_t INTEGER
            )
        """)
        db.execute("CREATE TABLE dataset_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.executemany("INSERT INTO dataset_metadata VALUES (?, ?)", [
            ("source", "Open Food Facts (community-contributed product data)"),
            ("database_license", "ODbL-1.0"),
            ("individual_contents_license", "DbCL-1.0"),
            ("schema_version", SCHEMA_VERSION),
            ("verification", "Unverified community data; compare with physical package"),
        ])
        batch = []
        for product in read_jsonl(source):
            read += 1
            item = make_candidate(product)
            if item is None:
                continue
            batch.append((
                item["gtin"], item["name"], item["brand"], item["ingredients"],
                item["ingredientsLanguage"], item["allergens"], item["traces"],
                json.dumps(item["countries"], ensure_ascii=False),
                json.dumps(item["additives"], ensure_ascii=False),
                item["productLanguage"], item["quantity"], item["servingBasis"],
                item["energyKcal"], item["fatGrams"], item["saturatedFatGrams"],
                item["carbohydrateGrams"], item["sugarsGrams"], item["fiberGrams"],
                item["proteinGrams"], item["saltGrams"], item["nutriScore"],
                item["novaGroup"], item["ecoScore"], item["offLastModifiedT"],
            ))
            if len(batch) >= batch_size:
                before = db.total_changes
                db.executemany(insert_sql, batch)
                inserted += db.total_changes - before
                batch.clear()
        if batch:
            before = db.total_changes
            db.executemany(insert_sql, batch)
            inserted += db.total_changes - before
        db.execute("CREATE INDEX idx_product_details_name ON product_details(name)")
        db.commit()
        db.execute("ANALYZE")
        db.commit()
    finally:
        db.close()
    return read, inserted


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path, help="Full OFF JSONL or JSONL.GZ export")
    parser.add_argument("--output", required=True, type=Path, help="Separate SQLite product details database")
    parser.add_argument("--batch-size", type=int, default=1000)
    args = parser.parse_args()
    if not args.input.is_file():
        parser.error(f"input file does not exist: {args.input}")
    try:
        read, inserted = build_database(args.input, args.output, args.batch_size)
    except (OSError, UnicodeError, ValueError, sqlite3.Error) as exc:
        parser.error(f"cannot build product database: {exc}")
    print(f"Read {read:,} JSONL rows; inserted {inserted:,} unique valid product records")
    print("This separate database is not bundled into the Android APK.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
