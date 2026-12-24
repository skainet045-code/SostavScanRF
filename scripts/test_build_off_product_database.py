import importlib.util
import json
import sqlite3
import tempfile
import unittest
import gzip
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "build_off_product_database.py"
SPEC = importlib.util.spec_from_file_location("build_off_product_database", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class OffProductDatabaseTests(unittest.TestCase):
    def test_builds_separate_sqlite_with_global_product_details(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "products.jsonl.gz"
            output = Path(directory) / "products.sqlite"
            products = [
                {
                    "code": "4601234567893",
                    "product_name": "International product",
                    "lc": "fr",
                    "ingredients_text_fr": "Eau, sucre",
                    "allergens_tags": ["en:milk"],
                    "traces_hierarchy": ["en:peanuts"],
                    "countries_tags": ["en:france", "en:belgium"],
                    "additives_tags": ["en:e330"],
                    "nutriments": {"energy-kcal_100g": "25", "proteins_100g": "2"}
                },
                {
                    "code": "04601234567893",
                    "product_name": "Leading zero product",
                    "ingredients_text": "Water"
                }
            ]
            with gzip.open(source, "wt", encoding="utf-8") as stream:
                for product in products:
                    stream.write(json.dumps(product) + "\n")

            read, inserted = MODULE.build_database(source, output, batch_size=1)
            self.assertEqual((read, inserted), (2, 2))

            db = sqlite3.connect(output)
            try:
                row = db.execute("""
                    SELECT gtin, ingredients, ingredients_language, allergens,
                           traces, countries_json, additives_json, energy_kcal,
                           protein_grams
                    FROM product_details WHERE gtin = ?
                """, ("4601234567893",)).fetchone()
                self.assertEqual(row[0:5], (
                    "4601234567893", "Eau, sucre", "fr",
                    "en:milk", "en:peanuts"
                ))
                self.assertEqual(json.loads(row[5]), ["en:france", "en:belgium"])
                self.assertEqual(json.loads(row[6]), ["en:e330"])
                self.assertEqual(row[7:], (25.0, 2.0))
                leading = db.execute(
                    "SELECT gtin FROM product_details WHERE name = ?",
                    ("Leading zero product",)
                ).fetchone()
                self.assertEqual(leading[0], "04601234567893")
                metadata = dict(db.execute("SELECT key, value FROM dataset_metadata"))
                self.assertEqual(metadata["database_license"], "ODbL-1.0")
                self.assertIn("Unverified", metadata["verification"])
            finally:
                db.close()

    def test_rejects_nonpositive_batch_size(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "empty.jsonl"
            source.write_text("", encoding="utf-8")
            with self.assertRaises(ValueError):
                MODULE.build_database(source, Path(directory) / "out.sqlite", 0)


if __name__ == "__main__":
    unittest.main()
