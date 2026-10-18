import json
import pathlib
import re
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

    def test_no_two_words_are_the_same_card(self):
        # Même écriture, même lecture, mêmes sens : deux cartes à apprendre deux fois.
        keys = [(row["hanzi"], row["pinyin"], json.dumps(row["meanings"], ensure_ascii=False))
                for row in self.catalog["vocabulary"]]
        self.assertEqual(len(keys), len(set(keys)))

    def test_the_merges_the_app_migrates_match_the_catalogue(self):
        # La progression d'un mot fondu est reportée par l'application : la table qu'elle tient
        # doit nommer des mots retirés, et les remplacer par des mots présents.
        source = (ASSET.parents[1] / "app/src/main/java/fr/hanzicoach/data/VocabularyMerges.kt").read_text(encoding="utf-8")
        merges = dict(re.findall(r'"(vocab-hsk-\d+)" to "(vocab-hsk-\d+)"', source))
        present = {row["id"] for row in self.catalog["vocabulary"]}
        self.assertTrue(merges)
        self.assertFalse(set(merges) & present)
        self.assertLessEqual(set(merges.values()), present)

    def test_the_handwriting_list_is_a_subset_of_the_reading_list(self):
        """Le standard ne demande jamais d'écrire ce qu'il n'a pas d'abord fait lire.

        C'est ce qui autorise `level` à rester le niveau de lecture, et `writeLevel` à n'être
        qu'une exigence supplémentaire posée par-dessus."""
        for row in self.catalog["characters"]:
            if row["writeLevel"] is not None:
                self.assertGreaterEqual(row["writeLevel"], row["level"], row["glyph"])

    def test_hsk_one_demands_no_handwriting_at_all(self):
        """Le chiffre qui a motivé toute la distinction : le HSK 1 fait lire 246 caractères et
        n'en fait écrire aucun. L'application les faisait tous tracer."""
        level_one = [row for row in self.catalog["characters"] if row["level"] == 1]
        self.assertEqual(246, len(level_one))
        self.assertEqual([], [row["glyph"] for row in level_one if row["writeLevel"] == 1])

    def test_ninety_five_characters_of_hsk_one_are_owed_at_hsk_two(self):
        """L'écriture retarde d'un niveau, et seulement du HSK 1 au HSK 2 : ces 95 caractères
        sont ce que l'anticipation fait travailler pendant le HSK 1."""
        level_one = [row for row in self.catalog["characters"] if row["level"] == 1]
        self.assertEqual(95, sum(1 for row in level_one if row["writeLevel"] == 2))

    def test_each_level_from_three_demands_its_own_hundred_and_fifty(self):
        """À partir du HSK 3, les 150 caractères à écrire sont pris dans la liste de lecture du
        même niveau : plus aucun décalage."""
        for level in range(3, 7):
            rows = [row for row in self.catalog["characters"] if row["level"] == level]
            written = [row["writeLevel"] for row in rows if row["writeLevel"] is not None]
            self.assertEqual(150, len(written), f"HSK {level}")
            self.assertEqual({level}, set(written), f"HSK {level}")

    def test_only_a_third_of_the_catalogue_is_ever_handwritten(self):
        """700 caractères sur 1 940 : c'est la mesure de ce que l'ancien modèle demandait en
        trop, et le repère qui dira qu'une resynchronisation a changé le standard."""
        written = [row for row in self.catalog["characters"] if row["writeLevel"] is not None]
        self.assertEqual(700, len(written))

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
