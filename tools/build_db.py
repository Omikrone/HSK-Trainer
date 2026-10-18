#!/usr/bin/env python3
"""Compile le catalogue HSK en une base SQLite prête à être ouverte par Room.

L'application charge cette base via `createFromAsset`, ce qui supprime tout parse au
démarrage. En contrepartie Room valide le schéma à l'ouverture : la moindre divergence de
table, de colonne, de type, de nullabilité ou d'index fait planter l'application. Le schéma
exporté par Room est donc la source de vérité — on exécute ses propres instructions `createSql`
et `setupQueries` plutôt que de les réécrire à la main.
"""
import argparse
import heapq
import json
import pathlib
import sqlite3
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from extract_decompositions import components_of

DEFAULT_CATALOG = pathlib.Path("data/catalog-v1.json")
DEFAULT_SCHEMA = pathlib.Path("app/schemas/fr.hanzicoach.data.catalog.CatalogDatabase/7.json")
DEFAULT_OUTPUT = pathlib.Path("app/src/main/assets/catalog.db")
DEFAULT_DECOMPOSITIONS = pathlib.Path("data/decompositions.json")
DEFAULT_SENTENCES = pathlib.Path("data/sentences-v1.json")


def fail(message):
    raise SystemExit(f"build_db: {message}")


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def introduction_order(characters, yields, decompositions):
    """Ordonne les caractères pour l'apprentissage : niveau, composants, rendement, simplicité.

    Trois critères, par priorité décroissante :

    1. **Niveau HSK.** Il domine tout : l'utilisateur vise un niveau d'examen.
    2. **Composants avant composés.** Apprendre 好 avant de connaître 女 et 子 revient à
       mémoriser une forme arbitraire ; dans l'autre sens, c'est une combinaison de deux
       briques connues. La contrainte n'est posée que si le composant est lui-même au
       programme et d'un niveau au plus égal, sinon elle contredirait le critère 1.
    3. **Rendement, puis simplicité.** À contrainte égale, un caractère présent dans vingt mots
       HSK est plus rentable qu'un caractère présent dans un seul ; à rendement égal, le moins
       de traits d'abord.
    """
    by_glyph = {c["glyph"]: c["id"] for c in characters}
    level_of = {c["id"]: c["level"] for c in characters}

    def sort_key(entry):
        return (entry["level"], -yields.get(entry["id"], 0), len(entry["strokes"]), entry["id"])

    dependencies = {}
    for entry in characters:
        decomposition = decompositions.get(entry["glyph"], {}).get("decomposition")
        components = set()
        for glyph in components_of(decomposition):
            component_id = by_glyph.get(glyph)
            if component_id and component_id != entry["id"] and level_of[component_id] <= entry["level"]:
                components.add(component_id)
        dependencies[entry["id"]] = components

    remaining = {entry["id"]: entry for entry in characters}
    blockers = {key: set(value) for key, value in dependencies.items()}
    dependents = {key: set() for key in remaining}
    for key, needed in dependencies.items():
        for component in needed:
            dependents[component].add(key)

    heap = [(sort_key(entry), entry["id"]) for entry in characters if not blockers[entry["id"]]]
    heapq.heapify(heap)
    ordered = []
    while remaining:
        while heap and heap[0][1] not in remaining:
            heapq.heappop(heap)
        if heap:
            _, chosen = heapq.heappop(heap)
        else:
            # Cycle de décomposition (deux caractères se citant l'un l'autre) : on tranche par
            # la clé de tri pour rester déterministe plutôt que de boucler indéfiniment.
            chosen = min(remaining, key=lambda key: sort_key(remaining[key]))
        entry = remaining.pop(chosen)
        ordered.append(entry)
        for dependent in dependents[chosen]:
            blockers[dependent].discard(chosen)
            if not blockers[dependent] and dependent in remaining:
                heapq.heappush(heap, (sort_key(remaining[dependent]), dependent))
    return ordered


def shown_decomposition(decomposition):
    """La décomposition telle que l'application l'affiche, ou rien.

    Make Me a Hanzi note « ？ » un composant qu'il n'a pas su identifier : 书 y devient « ⿻？丨 ».
    Montrée telle quelle, elle se lit comme un caractère manquant à l'affichage et n'apprend rien
    de plus que le radical, affiché à côté. L'ordre d'introduction, lui, garde la décomposition
    entière : il n'y cherche que les composants connus.
    """
    if decomposition is None or "？" in decomposition:
        return None
    return decomposition


def build_rows(catalog, decompositions=None, sentences=None):
    """Transforme le catalogue JSON en lignes par table, dans un ordre stable."""
    characters = catalog["characters"]
    vocabulary = catalog["vocabulary"]
    decompositions = decompositions or {}
    sentences = sentences or []

    # Rendement : dans combien de mots HSK distincts le caractère apparaît.
    yields = {}
    for entry in vocabulary:
        for char_id in set(entry.get("components", [])):
            yields[char_id] = yields.get(char_id, 0) + 1

    # L'ordre d'introduction est figé ici plutôt que recalculé à chaque séance : choisir les
    # caractères du jour devient un LIMIT sur un index au lieu d'un tri de 1 940 lignes.
    ordered = introduction_order(characters, yields, decompositions)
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
            # Absent du JSON tant qu'un caractère n'est jamais demandé à l'écrit — et absent de
            # tout un catalogue produit avant que la distinction 认读/书写 n'existe.
            "writeLevel": entry.get("writeLevel"),
            "pinyin": entry["pinyin"],
            "meanings": ";".join(entry["meanings"]),
            "strokeCount": len(entry["strokes"]),
            "radical": decompositions.get(entry["glyph"], {}).get("radical"),
            "decomposition": shown_decomposition(decompositions.get(entry["glyph"], {}).get("decomposition")),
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
            # SQLite n'a pas de booléen : Room lit un entier.
            "glossable": 1 if entry.get("glossable", True) else 0,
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

    known_items = known_characters | {entry["id"] for entry in vocabulary}
    sentence_rows = []
    sentence_item_rows = []
    for entry in sorted(sentences, key=lambda s: (s["level"], s["id"])):
        blank = entry["hanzi"][entry["blankStart"]:entry["blankStart"] + entry["blankLength"]]
        if not blank:
            fail(f"la phrase {entry['id']} a un trou vide")
        if entry["blankVocabId"] not in known_items:
            fail(f"la phrase {entry['id']} masque un mot absent: {entry['blankVocabId']}")
        sentence_rows.append({
            "id": entry["id"],
            "hanzi": entry["hanzi"],
            "french": entry["french"],
            "level": entry["level"],
            "blankVocabId": entry["blankVocabId"],
            "blankStart": entry["blankStart"],
            "blankLength": entry["blankLength"],
        })
        # (sentenceId, itemId) est la clé primaire : un mot répété dans la phrase ne doit
        # apparaître qu'une fois, à sa première position.
        seen = set()
        for position, item_id in enumerate(entry["items"]):
            if item_id not in known_items:
                fail(f"la phrase {entry['id']} référence un item absent: {item_id}")
            if item_id in seen:
                continue
            seen.add(item_id)
            sentence_item_rows.append({
                "sentenceId": entry["id"], "itemId": item_id, "position": position
            })

    return {
        "characters": character_rows,
        "character_graphics": graphics_rows,
        "vocabulary": vocabulary_rows,
        "character_words": word_rows,
        "sentences": sentence_rows,
        "sentence_items": sentence_item_rows,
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


def existing(path):
    path = pathlib.Path(path)
    if not path.exists():
        raise SystemExit(f"fichier introuvable : {path}")
    return path


def build(catalog_path, schema_path, output_path, decompositions_path=None, sentences_path=None):
    catalog = json.loads(pathlib.Path(catalog_path).read_text(encoding="utf-8"))
    schema = json.loads(pathlib.Path(schema_path).read_text(encoding="utf-8"))
    # Un chemin donné doit exister : ignoré sans bruit, un fichier mal nommé produisait une base
    # sans décompositions ou sans une seule phrase, que rien ne distinguait d'une bonne.
    decompositions = {}
    if decompositions_path is not None:
        decompositions = json.loads(existing(decompositions_path).read_text(encoding="utf-8"))["entries"]
    sentences = []
    if sentences_path is not None:
        sentences = json.loads(existing(sentences_path).read_text(encoding="utf-8"))["sentences"]
    rows = build_rows(catalog, decompositions, sentences)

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
    parser.add_argument("--decompositions", default=DEFAULT_DECOMPOSITIONS, type=pathlib.Path)
    parser.add_argument("--sentences", default=DEFAULT_SENTENCES, type=pathlib.Path)
    args = parser.parse_args()
    counts = build(args.catalog, args.schema, args.output, args.decompositions, args.sentences)
    size = args.output.stat().st_size / 1_000_000
    summary = ", ".join(f"{count} {table}" for table, count in counts.items())
    print(f"{args.output} : {summary} ({size:.1f} Mo)")


if __name__ == "__main__":
    main()
