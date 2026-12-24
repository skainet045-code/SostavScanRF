import importlib.util
import unittest
import gzip
import tempfile
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "import_off_candidates.py"
SPEC = importlib.util.spec_from_file_location("import_off_candidates", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class OffCandidateImportTests(unittest.TestCase):
    def test_accepts_valid_gtin_with_optional_ingredients(self):
        product = {
            "code": "4601234567893",
            "product_name": "Тестовый продукт",
            "ingredients_text": "Вода, сахар",
            "nutriments": {"energy-kcal_100g": "42", "fat_100g": "-1"},
        }
        candidate = MODULE.make_candidate(product)
        self.assertIsNotNone(candidate)
        self.assertEqual(candidate["gtin"], "4601234567893")
        self.assertEqual(candidate["energyKcal"], 42.0)
        self.assertIsNone(candidate["fatGrams"])
        self.assertEqual(candidate["reviewedAt"], None)
        self.assertEqual(candidate["candidateStatus"], "CANDIDATE_REQUIRES_PACKAGE_REVIEW")

    def test_rejects_invalid_gtin_or_missing_name(self):
        self.assertIsNone(MODULE.make_candidate({
            "code": "4601234567894", "product_name": "Товар",
            "ingredients_text": "Вода"
        }))
        self.assertIsNone(MODULE.make_candidate({
            "code": "4601234567893"
        }))

    def test_mobile_export_row_can_create_barcode_candidate_without_ingredients(self):
        candidate = MODULE.make_candidate({
            "code": "4601234567893", "product_name": "Продукт из мобильного экспорта",
            "brands": "Пример", "quantity": "500 ml", "nutriscore_grade": "b"
        })
        self.assertIsNotNone(candidate)
        self.assertIsNone(candidate["ingredients"])
        self.assertEqual(candidate["brand"], "Пример")
        self.assertEqual(candidate["quantity"], "500 ml")
        self.assertEqual(candidate["nutriScore"], "b")
        self.assertIsNone(candidate["reviewedAt"])

    def test_reads_mobile_tsv_rows_and_preserves_leading_zeroes(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "mobile.tsv"
            path.write_text(
                "code\tproduct_name\tbrands\tquantity\\n"
                "03012345678906\tТовар\tБренд\t100 g\\n",
                encoding="utf-8"
            )
            rows = list(MODULE.read_mobile_tsv(path))
        self.assertEqual(rows[0]["code"], "03012345678906")
        candidate = MODULE.make_candidate(rows[0])
        self.assertIsNotNone(candidate)
        self.assertEqual(candidate["gtin"], "03012345678906")

    def test_reads_gzip_mobile_tsv(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "mobile.tsv.gz"
            with gzip.open(path, "wt", encoding="utf-8", newline="") as stream:
                stream.write("code\tproduct_name\tbrands\n")
                stream.write("4601234567893\tГазированный товар\tБренд\n")
            rows = list(MODULE.read_mobile_tsv(path))
        self.assertEqual(rows[0]["product_name"], "Газированный товар")
        self.assertEqual(MODULE.make_candidate(rows[0])["brand"], "Бренд")

    def test_uses_volume_nutrition_only_when_present(self):
        candidate = MODULE.make_candidate({
            "code": "4601234567893", "product_name": "Напиток",
            "ingredients_text": "Вода", "quantity": "500 ml",
            "nutriments": {"energy-kcal_100ml": "18", "fat_100ml": "0.2"}
        })
        self.assertEqual(candidate["servingBasis"], "100 ml")
        self.assertEqual(candidate["energyKcal"], 18.0)
        self.assertEqual(candidate["fatGrams"], 0.2)

    def test_does_not_invent_values(self):
        candidate = MODULE.make_candidate({
            "code": "4601234567893", "product_name": "Товар",
            "ingredients_text": "Вода", "nutriments": {}
        })
        self.assertTrue(all(candidate[key] is None for key in (
            "energyKcal", "fatGrams", "saturatedFatGrams", "carbohydrateGrams",
            "sugarsGrams", "fiberGrams", "proteinGrams", "saltGrams"
        )))
        self.assertIsNone(candidate["reviewedAt"])


if __name__ == "__main__":
    unittest.main()
