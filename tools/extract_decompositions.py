#!/usr/bin/env python3
"""Extrait radicaux et décompositions de Make Me a Hanzi pour les seuls caractères HSK.

`dictionary.txt` fait 2,5 Mo et couvre bien plus que le HSK. On n'en retient que les 1 940
caractères du catalogue, ce qui donne un fichier assez petit pour être versionné — et la
génération de la base reste alors reproductible hors ligne.
"""
import argparse
import hashlib
import json
import pathlib

DEFAULT_CATALOG = pathlib.Path("data/catalog-v1.json")
DEFAULT_OUTPUT = pathlib.Path("data/decompositions.json")

# Opérateurs de description idéographique : ils décrivent l'agencement, pas un composant.
IDS_OPERATORS = set("⿰⿱⿲⿳⿴⿵⿶⿷⿸⿹⿺⿻⿼⿽⿾⿿")
UNKNOWN = "？"


def components_of(decomposition):
    """Composants réels d'une décomposition IDS, opérateurs et inconnus retirés."""
    if not decomposition:
        return []
    return [c for c in decomposition if c not in IDS_OPERATORS and c != UNKNOWN]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dictionary", required=True, type=pathlib.Path,
                        help="dictionary.txt de Make Me a Hanzi (un objet JSON par ligne)")
    parser.add_argument("--catalog", default=DEFAULT_CATALOG, type=pathlib.Path)
    parser.add_argument("--output", default=DEFAULT_OUTPUT, type=pathlib.Path)
    args = parser.parse_args()

    raw = args.dictionary.read_bytes()
    catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
    wanted = {row["glyph"] for row in catalog["characters"]}

    entries = {}
    for line in raw.decode("utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        row = json.loads(line)
        glyph = row.get("character")
        if glyph not in wanted:
            continue
        decomposition = row.get("decomposition") or None
        if decomposition in (UNKNOWN, ""):
            decomposition = None
        entries[glyph] = {
            "radical": row.get("radical") or None,
            "decomposition": decomposition,
        }

    missing = sorted(wanted - set(entries))
    payload = {
        "source": "makemeahanzi dictionary.txt",
        "sha256": hashlib.sha256(raw).hexdigest(),
        "entries": dict(sorted(entries.items())),
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(payload, ensure_ascii=False, indent=1, sort_keys=False) + "\n",
        encoding="utf-8",
    )
    print(f"{args.output} : {len(entries)} caractères enrichis, {len(missing)} sans entrée")
    if missing:
        print("  sans entrée :", "".join(missing[:40]))


if __name__ == "__main__":
    main()
