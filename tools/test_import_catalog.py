import json
import pathlib
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

class CatalogImportTest(unittest.TestCase):
    def test_valid_catalog_is_normalized(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory); source = root / "hsk.json"; graphics = root / "graphics.json"; output = root / "catalog.json"
            source.write_text(json.dumps([
                {"id": "char-ni", "type": "character", "hanzi": "你", "level": 1, "pinyin": "nǐ", "meanings_fr": ["tu"]},
                {"id": "word-ni", "type": "vocabulary", "hanzi": "你", "level": 1, "pinyin": "nǐ", "meanings_fr": ["tu"], "examples": [{"verified": False}, {"verified": True, "zh": "你呢？"}]}
            ]), encoding="utf-8")
            graphics.write_text(json.dumps([{"character": "你", "strokes": ["M0 0"], "medians": [[[0, 0], [1, 1]]]}]), encoding="utf-8")
            result = subprocess.run(["python3", str(ROOT / "tools/import_catalog.py"), "--hsk", str(source), "--graphics", str(graphics), "--output", str(output)], capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            catalog = json.loads(output.read_text(encoding="utf-8"))
            self.assertEqual(["char-ni"], catalog["vocabulary"][0]["components"])
            self.assertEqual(1, len(catalog["vocabulary"][0]["examples"]))

    def test_duplicate_id_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory); source = root / "hsk.json"; graphics = root / "graphics.json"
            row = {"id": "same", "type": "vocabulary", "hanzi": "你好", "level": 1, "pinyin": "nǐhǎo", "meanings_fr": ["bonjour"]}
            source.write_text(json.dumps([row, row]), encoding="utf-8"); graphics.write_text("[]", encoding="utf-8")
            result = subprocess.run(["python3", str(ROOT / "tools/import_catalog.py"), "--hsk", str(source), "--graphics", str(graphics), "--output", str(root / "out.json")], capture_output=True)
            self.assertNotEqual(0, result.returncode)

if __name__ == "__main__": unittest.main()
