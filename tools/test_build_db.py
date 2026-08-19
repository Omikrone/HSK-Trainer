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

SCHEMA = pathlib.Path(__file__).resolve().parents[1] / "app/schemas/fr.hanzicoach.data.catalog.CatalogDatabase/1.json"


def tiny_catalog():
    """Deux caractères et deux mots, dont un mot au caractère redoublé (人人)."""
    return {
        "characters": [
            {
                "id": "char-4eba", "glyph": "人", "level": 1, "pinyin": "ren2",
                "meanings": ["personne", "humain"],
                "strokes": ["M 1 1", "M 2 2"],
                "medians": [[[1, 1], [2, 2]], [[3, 3], [4, 4]]],
            },
            {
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
                "components": ["char-597d", "char-4eba"], "examples": [],
            },
            {
                "id": "vocab-2", "hanzi": "人人", "level": 2, "pinyin": "rén rén",
                "meanings": ["tout le monde"],
                "components": ["char-4eba", "char-4eba"], "examples": [],
            },
        ],
    }


class BuildDbTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.schema = json.loads(SCHEMA.read_text(encoding="utf-8"))
        cls.directory = tempfile.TemporaryDirectory()
        catalog_path = pathlib.Path(cls.directory.name) / "catalog.json"
        catalog_path.write_text(json.dumps(tiny_catalog()), encoding="utf-8")
        cls.output = pathlib.Path(cls.directory.name) / "catalog.db"
        cls.counts = build_db.build(catalog_path, SCHEMA, cls.output)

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

    def test_generation_is_byte_for_byte_reproducible(self):
        second = pathlib.Path(self.directory.name) / "again.db"
        catalog_path = pathlib.Path(self.directory.name) / "catalog.json"
        build_db.build(catalog_path, SCHEMA, second)
        self.assertEqual(self.output.read_bytes(), second.read_bytes())

    def test_a_word_referencing_an_unknown_character_is_rejected(self):
        broken = tiny_catalog()
        broken["vocabulary"][0]["components"] = ["char-absent"]
        path = pathlib.Path(self.directory.name) / "broken.json"
        path.write_text(json.dumps(broken), encoding="utf-8")
        with self.assertRaises(SystemExit):
            build_db.build(path, SCHEMA, pathlib.Path(self.directory.name) / "broken.db")


if __name__ == "__main__":
    unittest.main()
