#!/usr/bin/env python3
"""Compile le catalogue HSK en une base SQLite prête à être ouverte par Room.

L'application charge cette base via `createFromAsset`, ce qui supprime tout parse au
démarrage. En contrepartie Room valide le schéma à l'ouverture : la moindre divergence de
table, de colonne, de type, de nullabilité ou d'index fait planter l'application. Le schéma
exporté par Room est donc la source de vérité — on exécute ses propres instructions `createSql`
et `setupQueries` plutôt que de les réécrire à la main.
"""
import argparse
import json
import pathlib
import sqlite3

DEFAULT_CATALOG = pathlib.Path("data/catalog-v1.json")
DEFAULT_SCHEMA = pathlib.Path("app/schemas/fr.hanzicoach.data.catalog.CatalogDatabase/1.json")
DEFAULT_OUTPUT = pathlib.Path("app/src/main/assets/catalog.db")


def fail(message):
    raise SystemExit(f"build_db: {message}")


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def build_rows(catalog):
    """Transforme le catalogue JSON en lignes par table, dans un ordre stable."""
    characters = catalog["characters"]
    vocabulary = catalog["vocabulary"]

    # L'ordre d'introduction est figé ici plutôt que recalculé à chaque séance : choisir les
    # caractères du jour devient un LIMIT sur un index au lieu d'un tri de 1 940 lignes.
    ordered = sorted(characters, key=lambda c: (c["level"], len(c["strokes"]), c["id"]))
    intro_order = {c["id"]: rank for rank, c in enumerate(ordered, start=1)}

    character_rows = []
    graphics_rows = []
    for entry in ordered:
        if not entry.get("strokes") or not entry.get("medians"):
            fail(f"caractère sans tracé ni médiane: {entry['id']}")
        if len(entry["strokes"]) != len(entry["medians"]):
            fail(f"tracés et médianes désaccordés: {entry['id']}")
        character_rows.append({
            "id": entry["id"],
            "glyph": entry["glyph"],
            "level": entry["level"],
            "pinyin": entry["pinyin"],
            "meanings": ";".join(entry["meanings"]),
            "strokeCount": len(entry["strokes"]),
            # Renseignés plus tard depuis dictionary.txt de Make Me a Hanzi.
            "radical": None,
            "decomposition": None,
            "introOrder": intro_order[entry["id"]],
        })
        graphics_rows.append({
            "charId": entry["id"],
            "strokesJson": compact(entry["strokes"]),
            "mediansJson": compact(entry["medians"]),
        })

    known_characters = set(intro_order)
    vocabulary_rows = []
    word_rows = []
    for entry in sorted(vocabulary, key=lambda v: (v["level"], v["id"])):
        vocabulary_rows.append({
            "id": entry["id"],
            "hanzi": entry["hanzi"],
            "level": entry["level"],
            "pinyin": entry["pinyin"],
            "meanings": ";".join(entry["meanings"]),
        })
        # (charId, vocabId) est la clé primaire : un caractère répété dans un mot ne doit
        # apparaître qu'une fois, à sa première position.
        seen = set()
        for position, char_id in enumerate(entry.get("components", [])):
            if char_id not in known_characters:
                fail(f"le mot {entry['id']} référence un caractère absent: {char_id}")
            if char_id in seen:
                continue
            seen.add(char_id)
            word_rows.append({"charId": char_id, "vocabId": entry["id"], "position": position})

    return {
        "characters": character_rows,
        "character_graphics": graphics_rows,
        "vocabulary": vocabulary_rows,
        "character_words": word_rows,
    }


def write_database(connection, schema, rows):
    database = schema["database"]
    for entity in database["entities"]:
        table = entity["tableName"]
        connection.execute(entity["createSql"].replace("${TABLE_NAME}", table))
        for index in entity.get("indices", []):
            connection.execute(index["createSql"].replace("${TABLE_NAME}", table))

        if table not in rows:
            fail(f"aucune donnée fournie pour la table {table}")
        columns = [field["columnName"] for field in entity["fields"]]
        statement = "INSERT INTO `{}` ({}) VALUES ({})".format(
            table,
            ",".join(f"`{column}`" for column in columns),
            ",".join("?" for _ in columns),
        )
        for row in rows[table]:
            missing = set(columns) - set(row)
            if missing:
                fail(f"colonnes non renseignées dans {table}: {sorted(missing)}")
            connection.execute(statement, [row[column] for column in columns])

    # Sans ces deux requêtes, Room refuse d'ouvrir la base : il compare l'empreinte du schéma
    # compilé dans l'APK à celle stockée ici.
    for query in database["setupQueries"]:
        connection.execute(query)
    connection.execute(f"PRAGMA user_version = {int(database['version'])}")


def build(catalog_path, schema_path, output_path):
    catalog = json.loads(pathlib.Path(catalog_path).read_text(encoding="utf-8"))
    schema = json.loads(pathlib.Path(schema_path).read_text(encoding="utf-8"))
    rows = build_rows(catalog)

    output = pathlib.Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        output.unlink()

    connection = sqlite3.connect(output)
    try:
        with connection:
            write_database(connection, schema, rows)
        # VACUUM compacte et rend la sortie reproductible octet pour octet.
        connection.execute("VACUUM")
    finally:
        connection.close()
    return {table: len(items) for table, items in rows.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", default=DEFAULT_CATALOG, type=pathlib.Path)
    parser.add_argument("--schema", default=DEFAULT_SCHEMA, type=pathlib.Path)
    parser.add_argument("--output", default=DEFAULT_OUTPUT, type=pathlib.Path)
    args = parser.parse_args()
    counts = build(args.catalog, args.schema, args.output)
    size = args.output.stat().st_size / 1_000_000
    summary = ", ".join(f"{count} {table}" for table, count in counts.items())
    print(f"{args.output} : {summary} ({size:.1f} Mo)")


if __name__ == "__main__":
    main()
