#!/usr/bin/env python3
"""Build a compact, indexed SQLite barcode-to-name database from OFF mobile TSV.

The output is a lookup index only. It intentionally contains no ingredients,
nutrition, safety ratings, or verification claims. It is not a reviewed product
catalogue and must be attributed/licensed appropriately before distribution.
"""
from __future__ import annotations

import argparse
import csv
import gzip
import json
import re
import sqlite3
from pathlib import Path
from typing import Iterator
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))

from import_off_candidates import clean_text, valid_gtin

SOURCE = "Open Food Facts (community-contributed product data)"
LICENSE = "ODbL-1.0 database; DbCL-1.0 individual contents"


def read_mobile_tsv(path: Path) -> Iterator[dict[str, str]]:
    opener = gzip.open if path.suffix.lower() == ".gz" else open
    with opener(path, "rt", encoding="utf-8", newline="") as stream:
        reader = csv.DictReader(stream, delimiter="\t")
        if not reader.fieldnames or not ({"code", "barcode"} & set(reader.fieldnames)):
            raise ValueError("mobile TSV must have a code or barcode column")
        yield from reader


def extract_product_name(value: object) -> str | None:
    """Extract one human-readable name from OFF's localized mobile-export field."""
    if not isinstance(value, str):
        return None
    value = value.strip()
    if not value:
        return None

    # Some export versions encode localized values as JSON.
    try:
        localized = json.loads(value)
    except json.JSONDecodeError:
        localized = None

    if isinstance(localized, dict):
        localized = [localized]
    if isinstance(localized, list):
        candidates = [
            item for item in localized
            if isinstance(item, dict) and isinstance(item.get("text"), str)
        ]
        for preferred in ("main", "en"):
            for item in candidates:
                if item.get("lang") == preferred and clean_text(item["text"]):
                    return clean_text(item["text"])
        for item in candidates:
            if clean_text(item["text"]):
                return clean_text(item["text"])

    # The current compact TSV may serialize localized entries in a
    # language-tagged, brace-delimited representation rather than JSON.
    entries = re.findall(r"\\{([^{}]*)\\}", value)
    parsed: list[tuple[str, str]] = []
    for entry in entries:
        lang_match = re.search(r"""['"]?lang['"]?\\s*:\\s*['"]?([^,'"}\\s]+)""", entry)
        text_match = re.search(r"""['"]?text['"]?\\s*:\\s*(.*)$""", entry)
        if not text_match:
            continue
        text = text_match.group(1).strip().rstrip(",")
        if len(text) >= 2 and text[0] == text[-1] and text[0] in {"'", '"'}:
            text = text[1:-1]
        cleaned = clean_text(text)
        if cleaned:
            parsed.append((lang_match.group(1) if lang_match else "", cleaned))
    for preferred in ("main", "en"):
        for lang, name in parsed:
            if lang == preferred:
                return name
    if parsed:
        return parsed[0][1]

    # Plain text remains the normal fallback for older exports.
    return clean_text(value)


def build_index(source: Path, output: Path) -> tuple[int, int]:
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        output.unlink()
    rows_read = 0
    inserted = 0
    connection = sqlite3.connect(output)
    try:
        connection.execute("PRAGMA journal_mode=OFF")
        connection.execute("PRAGMA synchronous=OFF")
        connection.execute("CREATE TABLE barcode_index (gtin TEXT PRIMARY KEY, name TEXT NOT NULL, brand TEXT)")
        connection.execute("CREATE TABLE dataset_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        connection.executemany(
            "INSERT INTO dataset_metadata(key, value) VALUES (?, ?)",
            [("source", SOURCE), ("license", LICENSE), ("schema_version", "1")],
        )
        batch: list[tuple[str, str, str | None]] = []
        for row in read_mobile_tsv(source):
            rows_read += 1
            gtin = clean_text(row.get("code")) or clean_text(row.get("barcode"))
            name = extract_product_name(row.get("product_name")) or extract_product_name(row.get("product_name_en"))
            if not valid_gtin(gtin) or not name:
                continue
            batch.append((gtin, name, clean_text(row.get("brands"))))
            if len(batch) >= 5000:
                before = connection.total_changes
                connection.executemany("INSERT OR IGNORE INTO barcode_index VALUES (?, ?, ?)", batch)
                inserted += connection.total_changes - before
                batch.clear()
        if batch:
            before = connection.total_changes
            connection.executemany("INSERT OR IGNORE INTO barcode_index VALUES (?, ?, ?)", batch)
            inserted += connection.total_changes - before
        connection.commit()
        connection.execute("ANALYZE")
        connection.commit()
    finally:
        connection.close()
    return rows_read, inserted


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path, help="OFF mobile TSV or TSV.GZ export")
    parser.add_argument("--output", type=Path, default=Path("build/off_barcode_index.sqlite"))
    args = parser.parse_args()
    if not args.input.is_file():
        parser.error(f"input file does not exist: {args.input}")
    try:
        rows, count = build_index(args.input, args.output)
    except (OSError, UnicodeError, csv.Error, ValueError, sqlite3.Error) as exc:
        parser.error(f"cannot build barcode index: {exc}")
    print(f"Read {rows} rows; indexed {count} unique valid barcode/name pairs in {args.output}")
    print("Index contains names/brands only; it does not verify product identity or ingredients.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
