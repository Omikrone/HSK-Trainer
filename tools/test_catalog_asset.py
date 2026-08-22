import json
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from sync_catalog import canonical

ASSET = pathlib.Path(__file__).resolve().parents[1] / "data/catalog-v1.json"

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

    def test_every_word_carries_a_glossable_flag(self):
        self.assertTrue(all(isinstance(row["glossable"], bool) for row in self.catalog["vocabulary"]))

    def test_grammatical_words_are_not_glossable(self):
        """Les particules n'ont pas de sens autonome : jamais de carte « français → chinois »."""
        curated = {row["hanzi"]: row["glossable"] for row in self.catalog["vocabulary"]}
        for word in ("的", "了", "吗", "呢", "吧", "们", "个"):
            self.assertFalse(curated[word], word)
        for word in ("爱", "妈妈", "苹果", "医院", "工作"):
            self.assertTrue(curated[word], word)

    def test_curation_only_targets_words_of_the_catalogue(self):
        curation = json.loads((ASSET.parent / "corrections/glossable.json").read_text(encoding="utf-8"))
        known = {row["hanzi"] for row in self.catalog["vocabulary"]}
        self.assertEqual(set(), {key for key in curation if key != "__doc__"} - known)

    def test_the_deck_stays_overwhelmingly_glossable(self):
        """Garde-fou contre une curation qui déraperait et viderait le paquet de cartes."""
        glossable = sum(1 for row in self.catalog["vocabulary"] if row["glossable"])
        self.assertGreater(glossable, 0.95 * len(self.catalog["vocabulary"]))

    def test_characters_carry_the_reading_the_hsk_teaches(self):
        """Un caractère polyphonique doit porter la lecture enseignée, pas la première du dictionnaire.

        CFDICT a une entrée par lecture et les définitions suivent : garder la première venue
        mettait « douzaine » sur 打 (dá), « vrai » sur 的 (dí), « pénis » sur 鸟 (diǎo). Là où le
        HSK enseigne le caractère comme mot à lui seul, c'est lui qui fait foi ; ailleurs, la
        lecture est arbitrée à la main dans pinyin.json.
        """
        curated = json.loads((ASSET.parent / "corrections/pinyin.json").read_text(encoding="utf-8"))
        taught = {}
        for row in self.catalog["vocabulary"]:
            if len(row["hanzi"]) == 1:
                taught.setdefault(row["hanzi"], set()).update(canonical(p) for p in row["pinyin"].split("/"))
        for row in self.catalog["characters"]:
            glyph = row["glyph"]
            if glyph not in taught: continue
            expected = {canonical(curated[glyph])} if glyph in curated else taught[glyph]
            self.assertIn(canonical(row["pinyin"]), expected, f"{glyph} lu {row['pinyin']}")

    def test_curated_readings_target_characters_of_the_catalogue(self):
        curated = json.loads((ASSET.parent / "corrections/pinyin.json").read_text(encoding="utf-8"))
        glyphs = {row["glyph"] for row in self.catalog["characters"]}
        self.assertEqual(set(), {key for key in curated if key != "__doc__"} - glyphs)

    def test_common_characters_keep_their_ordinary_meaning(self):
        """Quelques repères tenus à la main : ce sont les gloses qu'un débutant voit en premier."""
        meanings = {row["glyph"]: row["meanings"] for row in self.catalog["characters"]}
        self.assertIn("frapper", meanings["打"])
        self.assertIn("oiseau", meanings["鸟"])
        self.assertIn("langue", meanings["语"])
        self.assertIn("feuille", meanings["叶"])

    def test_every_character_has_matching_graphics(self):
        for row in self.catalog["characters"]:
            self.assertTrue(row["strokes"], row["glyph"])
            self.assertEqual(len(row["strokes"]), len(row["medians"]), row["glyph"])

if __name__ == "__main__": unittest.main()
