#!/usr/bin/env python3
"""Vérifie le pipeline des phrases à trou.

Les enjeux tiennent en trois points : garder une phrase dont un mot dépasse le niveau visé la
rendrait injouable ; un trou mal placé rendrait la réponse indevinable ou visible à côté ; et une
sortie non déterministe ferait diverger le fichier commité à chaque exécution.
"""
import json
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import sync_sentences  # noqa: E402

CORPUS = pathlib.Path(__file__).resolve().parents[1] / "data/sentences-v1.json"


def catalog():
    """Un catalogue minuscule : trois mots du niveau 1, un du niveau 4, un caractère seul."""
    return {
        "vocabulary": [
            {"id": "vocab-1", "hanzi": "我", "level": 1},
            {"id": "vocab-2", "hanzi": "爱", "level": 1},
            {"id": "vocab-3", "hanzi": "你", "level": 1},
            {"id": "vocab-4", "hanzi": "机会", "level": 4},
        ],
        # 孩 est au programme sans être un mot autonome : la segmentation doit le rattraper.
        "characters": [{"id": "char-5b69", "glyph": "孩", "level": 2}],
    }


def tsv(rows):
    """`build` reçoit des octets déjà décompressés : c'est `read` qui défait le bz2."""
    return "\n".join("\t".join(row) for row in rows).encode("utf-8")


class SegmentationTest(unittest.TestCase):
    def setUp(self):
        entries = catalog()
        self.words = {row["hanzi"]: row for row in entries["vocabulary"]}
        self.characters = {row["glyph"]: row for row in entries["characters"]}

    def segment(self, text):
        return sync_sentences.segment(text, self.words, self.characters, 2)

    def test_longest_match_wins_over_single_characters(self):
        found = self.segment("我机会")
        self.assertEqual(["vocab-1", "vocab-4"], [entry["id"] for entry, _, _ in found])

    def test_a_catalogue_character_without_a_word_is_kept(self):
        found = self.segment("我孩")
        self.assertEqual(["vocab-1", "char-5b69"], [entry["id"] for entry, _, _ in found])

    def test_a_character_outside_the_programme_rejects_the_sentence(self):
        self.assertIsNone(self.segment("我姆"))

    def test_punctuation_is_skipped_not_rejected(self):
        found = self.segment("我，你。")
        self.assertEqual(["vocab-1", "vocab-3"], [entry["id"] for entry, _, _ in found])


class HomographTest(unittest.TestCase):
    def test_the_lowest_level_homograph_is_the_one_a_sentence_names(self):
        # 看 kàn est au HSK 1, 看 kān au HSK 5 : rattachée au second parce qu'il était lu en
        # dernier, toute phrase contenant 看 attendait le HSK 5.
        entries = {"vocabulary": [
            {"id": "vocab-kan1", "hanzi": "看", "level": 1},
            {"id": "vocab-kan5", "hanzi": "看", "level": 5},
            {"id": "vocab-hui3", "hanzi": "会", "level": 3},
            {"id": "vocab-hui1", "hanzi": "会", "level": 1},
        ]}
        words = sync_sentences.vocabulary_index(entries)
        self.assertEqual("vocab-kan1", words["看"]["id"])
        self.assertEqual("vocab-hui1", words["会"]["id"])

    def test_invisible_formatting_is_removed(self):
        self.assertEqual("我们走吧。", sync_sentences.clean("我们\u200b走\u00ad吧。 "))


class BlankChoiceTest(unittest.TestCase):
    def setUp(self):
        entries = catalog()
        self.words = {row["hanzi"]: row for row in entries["vocabulary"]}
        self.characters = {row["glyph"]: row for row in entries["characters"]}

    def blank(self, text):
        found = sync_sentences.segment(text, self.words, self.characters, 2)
        level = max(entry["level"] for entry, _, _ in found)
        entry, start, size = sync_sentences.choose_blank(found, level)
        return entry["id"], text[start:start + size]

    def test_the_blank_sits_on_a_word_of_the_sentence_own_level(self):
        # 机会 est de niveau 4, donc le niveau de la phrase : c'est lui qu'il faut masquer,
        # masquer 我 ferait une question triviale.
        self.assertEqual(("vocab-4", "机会"), self.blank("我爱机会"))

    def test_a_word_repeated_in_the_sentence_is_not_blanked(self):
        # 我 est deux fois dans la phrase : le masquer donnerait la réponse en clair à côté.
        identifier, _ = self.blank("我爱我")
        self.assertEqual("vocab-2", identifier)

    def test_the_blank_never_falls_on_a_bare_character(self):
        identifier, _ = self.blank("孩爱")
        self.assertTrue(identifier.startswith("vocab-"), identifier)


class BuildTest(unittest.TestCase):
    """Le pipeline complet, sur un corpus de quatre phrases, sans dépendre d'opencc."""

    @classmethod
    def setUpClass(cls):
        cls.original = sync_sentences.simplify
        # Les phrases du montage sont déjà en simplifié : neutraliser la conversion garde le test
        # exécutable là où opencc n'est pas installé, c'est-à-dire en intégration continue.
        sync_sentences.simplify = staticmethod(lambda sentences: dict(sentences))
        links = tsv([
            ("1", "101"), ("2", "102"), ("3", "103"), ("4", "104"), ("5", "105"), ("6", "106")
        ])
        chinese = tsv([
            ("1", "cmn", "我爱你。"),
            ("2", "cmn", "我爱机会。"),
            ("3", "cmn", "我姆你。"),        # caractère hors programme
            ("4", "cmn", "我是Tom。"),        # lettres latines
            ("5", "cmn", "我"),               # une seule unité
            ("6", "cmn", "我爱你！"),          # la même que la 1, à la ponctuation près
        ])
        french = tsv([
            ("101", "fra", "Je t'aime."),
            ("102", "fra", "J'aime les occasions."),
            ("103", "fra", "Rejetée."),
            ("104", "fra", "Je suis Tom."),
            ("105", "fra", "Moi."),
            ("106", "fra", "Je t'aime !"),
        ])
        cls.sentences, cls.counts, cls.rejected = sync_sentences.build(links, chinese, french, catalog())

    @classmethod
    def tearDownClass(cls):
        sync_sentences.simplify = cls.original

    def test_only_the_playable_sentences_survive(self):
        self.assertEqual(["sent-1", "sent-2"], [row["id"] for row in self.sentences])

    def test_each_rejection_is_counted_under_its_own_reason(self):
        self.assertEqual(1, self.rejected["hors catalogue"])
        self.assertEqual(1, self.rejected["caractères étrangers"])
        self.assertEqual(1, self.rejected["trop courte"])
        self.assertEqual(1, self.rejected["déjà vue"])

    def test_a_sentence_already_kept_is_not_kept_again_under_other_punctuation(self):
        # 我爱你。 et 我爱你！ feraient deux cartes identiques dans la même séance : elles sont
        # débloquées par les mêmes mots, donc introduites le même jour.
        self.assertEqual(["我爱你。", "我爱机会。"], [row["hanzi"] for row in self.sentences])

    def test_the_level_is_the_highest_of_the_sentence_units(self):
        self.assertEqual([1, 4], [row["level"] for row in self.sentences])

    def test_the_blank_offsets_point_at_the_word_they_name(self):
        for row in self.sentences:
            start, length = row["blankStart"], row["blankLength"]
            with self.subTest(sentence=row["id"]):
                self.assertIn(row["hanzi"][start:start + length], ("我", "爱", "你", "机会"))


class CorpusTest(unittest.TestCase):
    """Le fichier commité, celui qui sera compilé dans la base."""

    @classmethod
    def setUpClass(cls):
        cls.corpus = json.loads(CORPUS.read_text(encoding="utf-8"))
        cls.sentences = cls.corpus["sentences"]

    def test_every_level_is_represented_in_useful_numbers(self):
        by_level = {}
        for row in self.sentences:
            by_level[row["level"]] = by_level.get(row["level"], 0) + 1
        self.assertEqual(set(range(1, 7)), set(by_level))
        self.assertGreater(by_level[1], 800, "trop peu de phrases pour commencer au HSK 1")

    def test_identifiers_are_unique(self):
        self.assertEqual(len(self.sentences), len({row["id"] for row in self.sentences}))

    def test_no_sentence_is_said_twice(self):
        """Deux fois la même phrase, ce sont deux cartes identiques dans la même séance."""
        seen = set()
        twice = []
        for row in self.sentences:
            text = sync_sentences.bare(row["hanzi"])
            if text in seen:
                twice.append(row["hanzi"])
            seen.add(text)
        self.assertEqual([], twice[:5], f"{len(twice)} phrases en double")

    def test_the_blank_is_inside_the_sentence_and_never_covers_it_whole(self):
        for row in self.sentences:
            start, length = row["blankStart"], row["blankLength"]
            with self.subTest(sentence=row["id"]):
                self.assertGreaterEqual(start, 0)
                self.assertLessEqual(start + length, len(row["hanzi"]))
                self.assertLess(length, len(row["hanzi"]))

    def test_the_blank_word_belongs_to_the_sentence_units(self):
        for row in self.sentences:
            self.assertIn(row["blankVocabId"], row["items"], row["id"])

    def test_no_sentence_carries_latin_letters_or_digits(self):
        for row in self.sentences:
            self.assertIsNone(sync_sentences.FOREIGN.search(row["hanzi"]), row["hanzi"])


if __name__ == "__main__":
    unittest.main()
