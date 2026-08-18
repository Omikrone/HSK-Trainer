#!/usr/bin/env python3
"""Normalize prepared HSK/CFDICT/Make Me a Hanzi JSON into the app catalog.

Input is deliberately explicit and reproducible; upstream downloads are kept out of
the build so a data review can be committed separately.
"""
import argparse, json, pathlib, sys

def fail(message):
    print(f"catalog validation: {message}", file=sys.stderr); raise SystemExit(1)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--hsk", required=True, type=pathlib.Path)
    parser.add_argument("--graphics", required=True, type=pathlib.Path)
    parser.add_argument("--output", required=True, type=pathlib.Path)
    args = parser.parse_args()
    hsk = json.loads(args.hsk.read_text(encoding="utf-8"))
    graphics = {row["character"]: row for row in json.loads(args.graphics.read_text(encoding="utf-8"))}
    seen, characters, vocabulary = set(), [], []
    for row in hsk:
        identifier = row.get("id")
        if not identifier or identifier in seen: fail(f"identifiant absent ou dupliqué: {identifier}")
        seen.add(identifier)
        if not row.get("pinyin") or not row.get("meanings_fr"): fail(f"pinyin/définition manquant: {identifier}")
        if not 1 <= int(row.get("level", 0)) <= 6: continue
        if row["type"] == "character":
            graphic = graphics.get(row["hanzi"])
            if not graphic or not graphic.get("strokes") or not graphic.get("medians"): fail(f"graphisme manquant: {identifier}")
            characters.append({**row, "strokes": graphic["strokes"], "medians": graphic["medians"]})
        elif row["type"] == "vocabulary": vocabulary.append(row)
        else: fail(f"type inconnu: {identifier}")
    component_ids = {row["hanzi"]: row["id"] for row in characters}
    for word in vocabulary:
        word["components"] = [component_ids[c] for c in word["hanzi"] if c in component_ids]
        word["examples"] = [e for e in word.get("examples", []) if e.get("verified") is True]
    output = {"schemaVersion": 1, "sourceVersions": hsk[0].get("sourceVersions", {}) if hsk else {}, "characters": characters, "vocabulary": vocabulary}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(characters)} caractères, {len(vocabulary)} mots")

if __name__ == "__main__": main()

