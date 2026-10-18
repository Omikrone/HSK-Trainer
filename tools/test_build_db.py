#!/usr/bin/env python3
"""Vérifie que la base générée est exactement celle que Room attend.

L'enjeu de ces tests est un plantage au démarrage : Room compare le schéma compilé dans l'APK
à celui de la base livrée, et refuse de l'ouvrir au moindre écart. Une erreur ici ne se verrait
donc qu'à l'exécution, sur l'appareil.
"""
import json
import pathlib
import sqlite3
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import build_db  # noqa: E402

SCHEMA = pathlib.Path(__file__).resolve().parents[1] / "app/schemas/fr.hanzicoach.data.catalog.CatalogDatabase/7.json"


def tiny_catalog():
    """Deux caractères et deux mots, dont un mot au caractère redoublé (人人)."""
    return {
        "characters": [
            {
                # Demandé à l'écrit un niveau plus tard que sa lecture : le cas des 95
                # caractères du HSK 1 que le HSK 2 exige de savoir tracer.
                "id": "char-4eba", "glyph": "人", "level": 1, "writeLevel": 2, "pinyin": "ren2",
                "meanings": ["personne", "humain"],
                "strokes": ["M 1 1", "M 2 2"],
                "medians": [[[1, 1], [2, 2]], [[3, 3], [4, 4]]],
            },
            {
                # Aucun `writeLevel` : un catalogue produit avant que la distinction 认读/书写
                # n'existe doit encore se compiler, et le caractère passe en lecture seule.
                "id": "char-597d", "glyph": "好", "level": 2, "pinyin": "hao3",
                "meanings": ["bien"],
                "strokes": ["M 1 1", "M 2 2", "M 3 3", "M 4 4", "M 5 5", "M 6 6"],
                "medians": [[[1, 1]], [[2, 2]], [[3, 3]], [[4, 4]], [[5, 5]], [[6, 6]]],
            },
        ],
        "vocabulary": [
            {
                "id": "vocab-1", "hanzi": "好人", "level": 1, "pinyin": "hǎo rén",
                "meanings": ["quelqu'un de bien"],
                "components": ["char-597d", "char-4eba"], "examples": [], "glossable": True,
            },
            {
                "id": "vocab-2", "hanzi": "人人", "level": 2, "pinyin": "rén rén",
                "meanings": ["tout le monde"],
                "components": ["char-4eba", "char-4eba"], "examples": [], "glossable": False,
            },
        ],
    }


def tiny_sentences():
    """Deux phrases : l'une masque un mot, l'autre s'appuie sur un caractère isolé."""
    return [
        {
            "id": "sent-1", "hanzi": "好人人", "french": "Quelqu'un de bien.", "level": 1,
            "blankVocabId": "vocab-1", "blankStart": 0, "blankLength": 2,
            "items": ["vocab-1", "char-4eba"],
        },
        {
            "id": "sent-2", "hanzi": "人人好人", "french": "Tout le monde est bien.", "level": 2,
            "blankVocabId": "vocab-2", "blankStart": 0, "blankLength": 2,
            # vocab-1 revient deux fois : la clé primaire ne doit pas s'en offusquer.
            "items": ["vocab-2", "vocab-1", "vocab-1"],
        },
    ]


class BuildDbTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = json.loads(SCHEMA.read_text(encoding="utf-8"))
        cls.directory = tempfile.TemporaryDirectory()
        catalog_path = pathlib.Path(cls.directory.name) / "catalog.json"
        catalog_path.write_text(json.dumps(tiny_catalog()), encoding="utf-8")
        sentences_path = pathlib.Path(cls.directory.name) / "sentences.json"
        sentences_path.write_text(json.dumps({"sentences": tiny_sentences()}), encoding="utf-8")
        cls.output = pathlib.Path(cls.directory.name) / "catalog.db"
        cls.counts = build_db.build(catalog_path, SCHEMA, cls.output, None, sentences_path)

    @classmethod
    def tearDownClass(cls):
        cls.directory.cleanup()

    def connect(self):
        return sqlite3.connect(self.output)

    def test_identity_hash_matches_the_exported_schema(self):
        with self.connect() as connection:
            stored = connection.execute("SELECT identity_hash FROM room_master_table WHERE id = 42").fetchone()
        self.assertIsNotNone(stored, "room_master_table absente : Room refuserait d'ouvrir la base")
        self.assertEqual(self.schema["database"]["identityHash"], stored[0])

    def test_user_version_matches_the_schema_version(self):
        with self.connect() as connection:
            version = connection.execute("PRAGMA user_version").fetchone()[0]
        self.assertEqual(self.schema["database"]["version"], version)

    def test_every_column_matches_the_schema(self):
        """Le test qui protège du plantage au démarrage : nom, type, nullabilité et clé primaire."""
        with self.connect() as connection:
            for entity in self.schema["database"]["entities"]:
                table = entity["tableName"]
                actual = {
                    row[1]: {"type": row[2], "notNull": bool(row[3]), "pk": bool(row[5])}
                    for row in connection.execute(f"PRAGMA table_info(`{table}`)")
                }
                primary = set(entity["primaryKey"]["columnNames"])
                for field in entity["fields"]:
                    column = field["columnName"]
                    with self.subTest(table=table, column=column):
                        self.assertIn(column, actual)
                        self.assertEqual(field["affinity"], actual[column]["type"])
                        self.assertEqual(field.get("notNull", False), actual[column]["notNull"])
                        self.assertEqual(column in primary, actual[column]["pk"])
                self.assertEqual(
                    {field["columnName"] for field in entity["fields"]},
                    set(actual),
                    f"colonnes en trop ou manquantes dans {table}",
                )

    def test_every_declared_index_exists(self):
        with self.connect() as connection:
            for entity in self.schema["database"]["entities"]:
                table = entity["tableName"]
                present = {row[1] for row in connection.execute(f"PRAGMA index_list(`{table}`)")}
                for index in entity.get("indices", []):
                    with self.subTest(index=index["name"]):
                        self.assertIn(index["name"], present)

    def test_the_handwriting_level_survives_the_compilation(self):
        """Ce que le standard demande à l'écrit doit arriver jusqu'à la base, ou l'application
        refera tracer les 246 caractères du HSK 1 que le HSK n'exige qu'en lecture."""
        with self.connect() as connection:
            rows = dict(connection.execute("SELECT glyph, writeLevel FROM characters"))
        self.assertEqual(2, rows["人"])

    def test_a_character_without_the_field_is_read_only(self):
        """Même repli que `glossable` : l'absence vaut « jamais demandé à l'écrit », pas une
        erreur de compilation."""
        with self.connect() as connection:
            rows = dict(connection.execute("SELECT glyph, writeLevel FROM characters"))
        self.assertIsNone(rows["好"])

    def test_intro_order_is_a_gapless_sequence_ordered_by_level_then_strokes(self):
        with self.connect() as connection:
            rows = connection.execute(
                "SELECT introOrder, level, strokeCount FROM characters ORDER BY introOrder"
            ).fetchall()
        self.assertEqual(list(range(1, len(rows) + 1)), [row[0] for row in rows])
        self.assertEqual(sorted(rows, key=lambda r: (r[1], r[2])), rows)

    def test_a_repeated_character_does_not_duplicate_a_word_link(self):
        with self.connect() as connection:
            links = connection.execute(
                "SELECT charId, position FROM character_words WHERE vocabId = 'vocab-2'"
            ).fetchall()
        self.assertEqual([("char-4eba", 0)], links)

    def test_meanings_are_joined_and_stroke_count_derived(self):
        with self.connect() as connection:
            row = connection.execute(
                "SELECT meanings, strokeCount, radical, decomposition FROM characters WHERE id = 'char-4eba'"
            ).fetchone()
        self.assertEqual("personne;humain", row[0])
        self.assertEqual(2, row[1])
        self.assertIsNone(row[2])
        self.assertIsNone(row[3])

    def test_a_decomposition_with_an_unknown_component_is_not_shown(self):
        self.assertIsNone(build_db.shown_decomposition("⿻？丨"))
        self.assertIsNone(build_db.shown_decomposition(None))
        self.assertEqual("⿰女子", build_db.shown_decomposition("⿰女子"))

    def test_glossable_is_stored_as_an_integer_flag(self):
        with self.connect() as connection:
            rows = dict(connection.execute("SELECT id, glossable FROM vocabulary"))
        self.assertEqual({"vocab-1": 1, "vocab-2": 0}, rows)

    def test_a_word_without_the_flag_stays_glossable(self):
        """Un catalogue antérieur au champ ne doit pas faire disparaitre tout le vocabulaire."""
        rows = build_db.build_rows({"characters": tiny_catalog()["characters"], "vocabulary": [
            {"id": "vocab-3", "hanzi": "人", "level": 1, "pinyin": "rén",
             "meanings": ["personne"], "components": ["char-4eba"], "examples": []}
        ]})
        self.assertEqual(1, rows["vocabulary"][0]["glossable"])

    def test_sentences_carry_their_blank(self):
        with self.connect() as connection:
            row = connection.execute(
                "SELECT hanzi, blankVocabId, blankStart, blankLength FROM sentences WHERE id = 'sent-1'"
            ).fetchone()
        self.assertEqual("好人人", row[0])
        self.assertEqual("vocab-1", row[1])
        self.assertEqual("好人", row[0][row[2]:row[2] + row[3]])

    def test_a_repeated_item_does_not_duplicate_a_sentence_link(self):
        with self.connect() as connection:
            links = connection.execute(
                "SELECT itemId, position FROM sentence_items WHERE sentenceId = 'sent-2' ORDER BY position"
            ).fetchall()
        self.assertEqual([("vocab-2", 0), ("vocab-1", 1)], links)

    def test_a_sentence_link_may_name_a_character(self):
        with self.connect() as connection:
            links = connection.execute(
                "SELECT itemId FROM sentence_items WHERE sentenceId = 'sent-1' ORDER BY position"
            ).fetchall()
        self.assertEqual([("vocab-1",), ("char-4eba",)], links)

    def test_a_missing_sentence_file_fails_the_build(self):
        catalog_path = pathlib.Path(self.directory.name) / "catalog.json"
        catalog_path.write_text(json.dumps(tiny_catalog()), encoding="utf-8")
        with self.assertRaises(SystemExit):
            build_db.build(catalog_path, SCHEMA, pathlib.Path(self.directory.name) / "x.db", None,
                           pathlib.Path(self.directory.name) / "absent.json")

    def test_a_sentence_naming_an_unknown_item_fails_the_build(self):
        """Un lien pendant ne se verrait qu'à la séance, sur une phrase impossible à sélectionner."""
        broken = dict(tiny_sentences()[0], items=["vocab-1", "vocab-inconnu"])
        with self.assertRaises(SystemExit):
            build_db.build_rows(tiny_catalog(), None, [broken])

    def test_generation_is_byte_for_byte_reproducible(self):
        second = pathlib.Path(self.directory.name) / "again.db"
        catalog_path = pathlib.Path(self.directory.name) / "catalog.json"
        sentences_path = pathlib.Path(self.directory.name) / "sentences.json"
        build_db.build(catalog_path, SCHEMA, second, None, sentences_path)
        self.assertEqual(self.output.read_bytes(), second.read_bytes())

    def test_a_word_referencing_an_unknown_character_is_rejected(self):
        broken = tiny_catalog()
        broken["vocabulary"][0]["components"] = ["char-absent"]
        path = pathlib.Path(self.directory.name) / "broken.json"
        path.write_text(json.dumps(broken), encoding="utf-8")
        with self.assertRaises(SystemExit):
            build_db.build(path, SCHEMA, pathlib.Path(self.directory.name) / "broken.db")



class IntroductionOrderTest(unittest.TestCase):
    """L'ordre d'introduction est ce qui décide des 5 caractères appris chaque jour."""

    @staticmethod
    def character(char_id, glyph, level, strokes):
        return {"id": char_id, "glyph": glyph, "level": level, "pinyin": "x",
                "meanings": ["x"], "strokes": ["M"] * strokes,
                "medians": [[[0, 0]]] * strokes}

    def order(self, characters, yields, decompositions):
        ordered = build_db.introduction_order(characters, yields, decompositions)
        return [entry["glyph"] for entry in ordered]

    def test_hsk_level_dominates_every_other_criterion(self):
        characters = [
            self.character("a", "女", 3, 3),
            self.character("b", "子", 1, 3),
        ]
        # Même avec un rendement écrasant, un caractère HSK 3 ne passe pas devant un HSK 1.
        self.assertEqual(["子", "女"], self.order(characters, {"a": 500, "b": 1}, {}))

    def test_components_are_introduced_before_the_characters_they_compose(self):
        characters = [
            self.character("hao", "好", 1, 6),
            self.character("nv", "女", 1, 3),
            self.character("zi", "子", 1, 3),
        ]
        # 好 a le meilleur rendement, mais il est composé de 女 et 子 : il doit attendre.
        decompositions = {"好": {"decomposition": "⿰女子", "radical": "女"}}
        ordered = self.order(characters, {"hao": 99, "nv": 5, "zi": 4}, decompositions)
        self.assertEqual("好", ordered[-1])
        self.assertLess(ordered.index("女"), ordered.index("好"))
        self.assertLess(ordered.index("子"), ordered.index("好"))

    def test_a_higher_level_component_does_not_hold_back_a_lower_level_character(self):
        characters = [
            self.character("low", "低", 1, 7),
            self.character("high", "氐", 5, 5),
        ]
        decompositions = {"低": {"decomposition": "⿰亻氐", "radical": "亻"}}
        # Sinon on ferait remonter un caractère HSK 5 dans le programme HSK 1.
        self.assertEqual(["低", "氐"], self.order(characters, {}, decompositions))

    def test_yield_breaks_ties_before_stroke_count(self):
        characters = [
            self.character("rare", "丐", 1, 4),
            self.character("common", "说", 1, 9),
        ]
        # 说 a plus de traits mais sert dans bien plus de mots : il vient d'abord.
        self.assertEqual(["说", "丐"], self.order(characters, {"rare": 1, "common": 80}, {}))

    def test_a_decomposition_cycle_still_terminates(self):
        characters = [self.character("a", "甲", 1, 5), self.character("b", "乙", 1, 1)]
        decompositions = {"甲": {"decomposition": "⿰乙x"}, "乙": {"decomposition": "⿰甲x"}}
        ordered = self.order(characters, {}, decompositions)
        self.assertEqual({"甲", "乙"}, set(ordered))
        self.assertEqual(2, len(ordered))

if __name__ == "__main__":
    unittest.main()
