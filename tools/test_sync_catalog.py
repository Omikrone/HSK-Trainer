import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import sync_catalog  # noqa: E402


class DefinitionsTest(unittest.TestCase):
    def test_a_slash_inside_parentheses_does_not_split_the_meaning(self):
        self.assertEqual(
            ["terrasse", "(classif. pour certaines machines, grues/ordinateurs...)", "scène"],
            sync_catalog.split_definitions("terrasse/(classif. pour certaines machines, grues/ordinateurs...)/scène"),
        )

    def test_a_classifier_keeps_what_it_counts(self):
        self.assertEqual("classificateur (pour les arbres)", sync_catalog.classifier("(classif. pour les arbres)"))
        self.assertEqual(
            "classificateur (pour les séries (jeux de cartes), les visages)",
            sync_catalog.classifier("(classif. pour les séries (jeux de cartes), les visages)"),
        )
        self.assertEqual("classificateur", sync_catalog.classifier("(classif)"))

    def test_a_proper_noun_is_never_the_default_reading(self):
        entry = sync_catalog.choose([("Hua4", ["Mont Hua"]), ("hua2", ["Chine"])], [])
        self.assertEqual("hua2", entry[0])

    def test_a_correction_can_name_one_reading_of_a_homograph(self):
        corrections = {"只|zhī": ["classificateur"], "看": ["regarder"]}
        self.assertEqual(["classificateur"], sync_catalog.correction(corrections, "只", "zhī"))
        self.assertIsNone(sync_catalog.correction(corrections, "只", "zhǐ"))
        self.assertEqual(["regarder"], sync_catalog.correction(corrections, "看", "kàn"))


class MergeTest(unittest.TestCase):
    def test_identical_words_merge_into_the_lowest_level(self):
        row = lambda identifier, level: {"id": identifier, "hanzi": "本", "level": level,
                                         "pinyin": "běn", "meanings": ["racine"]}
        kept, merged = sync_catalog.merge_duplicates([row("vocab-hsk-10", 1), row("vocab-hsk-2040", 5)])
        self.assertEqual(["vocab-hsk-10"], [entry["id"] for entry in kept])
        self.assertEqual({"vocab-hsk-2040": "vocab-hsk-10"}, merged)

    def test_homographs_that_read_differently_stay_apart(self):
        kept, merged = sync_catalog.merge_duplicates([
            {"id": "a", "hanzi": "看", "level": 1, "pinyin": "kàn", "meanings": ["regarder"]},
            {"id": "b", "hanzi": "看", "level": 5, "pinyin": "kān", "meanings": ["surveiller"]},
        ])
        self.assertEqual(2, len(kept))
        self.assertEqual({}, merged)


if __name__ == "__main__":
    unittest.main()
