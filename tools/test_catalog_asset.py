import json
import pathlib
import unittest

ASSET = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets/catalog-v1.json"

class CatalogAssetTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls): cls.catalog = json.loads(ASSET.read_text(encoding="utf-8"))

    def test_complete_hsk_one_to_six_counts(self):
        self.assertGreaterEqual(len(self.catalog["characters"]), 1900)
        self.assertGreaterEqual(len(self.catalog["vocabulary"]), 5300)
        self.assertEqual(set(range(1, 7)), {row["level"] for row in self.catalog["vocabulary"]})

    def test_ids_and_required_fields_are_valid(self):
        rows = self.catalog["characters"] + self.catalog["vocabulary"]
        self.assertEqual(len(rows), len({row["id"] for row in rows}))
        self.assertTrue(all(row["pinyin"] and row["meanings"] for row in rows))

    def test_every_character_has_matching_graphics(self):
        for row in self.catalog["characters"]:
            self.assertTrue(row["strokes"], row["glyph"])
            self.assertEqual(len(row["strokes"]), len(row["medians"]), row["glyph"])

if __name__ == "__main__": unittest.main()
