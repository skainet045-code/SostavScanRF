import importlib.util
import sqlite3
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "build_off_barcode_index.py"
SPEC = importlib.util.spec_from_file_location("build_off_barcode_index", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class OffBarcodeIndexTests(unittest.TestCase):
    def test_builds_index_streaming_valid_rows_and_keeps_leading_zeroes(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "mobile.tsv"
            output = Path(directory) / "barcode.sqlite"
            source.write_text(
                "code\tproduct_name\tbrands\n"
                "04601234567893\tТовар A\tБренд A\n"
                "04601234567893\tДубликат\tДругой бренд\n"
                "4601234567894\tНеверная контрольная цифра\t\n"
                "04601234567893\t\tБез названия\n",
                encoding="utf-8"
            )
            rows, inserted = MODULE.build_index(source, output)
            self.assertEqual(rows, 4)
            self.assertEqual(inserted, 1)
            with sqlite3.connect(output) as db:
                record = db.execute(
                    "SELECT gtin, name, brand FROM barcode_index"
                ).fetchone()
                self.assertEqual(record, ("04601234567893", "Товар A", "Бренд A"))
                metadata = dict(db.execute("SELECT key, value FROM dataset_metadata"))
                self.assertIn("ODbL-1.0", metadata["license"])

    def test_rejects_missing_barcode_column(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "bad.tsv"
            output = Path(directory) / "barcode.sqlite"
            source.write_text("product_name\nТовар\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                MODULE.build_index(source, output)


if __name__ == "__main__":
    unittest.main()
