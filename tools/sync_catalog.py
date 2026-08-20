#!/usr/bin/env python3
"""Build the complete, offline HSK 1–6 catalogue from pinned upstream formats."""
import argparse, hashlib, json, pathlib, re, urllib.request

LEVELS = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6}
HAN = re.compile(r"[\u3400-\u9fff]")

def read(source: str) -> bytes:
    path = pathlib.Path(source)
    if path.exists(): return path.read_bytes()
    with urllib.request.urlopen(source, timeout=90) as response: return response.read()

def level(name: str):
    match = re.search(r"([一二三四五六])级", name or "")
    return LEVELS.get(match.group(1)) if match else None

def dictionary(data: bytes):
    result = {}
    for raw in data.decode("utf-8-sig").splitlines():
        match = re.match(r"\S+\s+(\S+)\s+\[([^]]+)\]\s+/(.*)/$", raw.strip())
        if not match: continue
        simplified, pinyin, definitions = match.groups()
        meanings = []
        for definition in definitions.split("/"):
            definition = re.sub(r"\(classif[^)]*\)", "classificateur", definition, flags=re.I)
            definition = re.sub(r"\(part\)", "particule", definition, flags=re.I)
            cleaned = re.sub(r"\s*\((?:n\.v\.|adj|adv|v|n|prop|expr|prép)[^)]*\)\s*", " ", definition, flags=re.I).strip(" ,;")
            if cleaned and cleaned not in meanings: meanings.append(cleaned)
        if meanings: result.setdefault(simplified, (pinyin, meanings))
    return result

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--words", required=True); parser.add_argument("--characters", required=True)
    parser.add_argument("--cfdict", required=True); parser.add_argument("--graphics", required=True)
    parser.add_argument("--corrections", default="data/corrections/fr.json"); parser.add_argument("--pinyin-corrections", default="data/corrections/pinyin.json"); parser.add_argument("--examples", default="data/examples/verified.json"); parser.add_argument("--glossable", default="data/corrections/glossable.json"); parser.add_argument("--output", required=True, type=pathlib.Path)
    args = parser.parse_args()
    blobs = {name: read(value) for name, value in (("words", args.words), ("characters", args.characters), ("cfdict", args.cfdict), ("graphics", args.graphics))}
    words_source = json.loads(blobs["words"])["data"]["records"]
    chars_source = json.loads(blobs["characters"])["data"]["records"]
    french = dictionary(blobs["cfdict"]); corrections = json.loads(pathlib.Path(args.corrections).read_text(encoding="utf-8")); pinyin_corrections = json.loads(pathlib.Path(args.pinyin_corrections).read_text(encoding="utf-8")); examples = json.loads(pathlib.Path(args.examples).read_text(encoding="utf-8")); non_glossable = {key for key in json.loads(pathlib.Path(args.glossable).read_text(encoding="utf-8")) if key != "__doc__"}
    graphics = {row["character"]: row for line in blobs["graphics"].decode().splitlines() if (row := json.loads(line))["character"]}

    char_levels = {}
    for row in chars_source:
        match = re.fullmatch(r"HSK([1-6])", row.get("examLevelId", ""))
        if match: char_levels[row["word"]] = min(int(match.group(1)), char_levels.get(row["word"], 9))
    characters = []
    for glyph, hsk_level in sorted(char_levels.items(), key=lambda pair: (pair[1], pair[0])):
        graphic = graphics.get(glyph); entry = french.get(glyph); meanings = corrections.get(glyph) or (entry[1] if entry else None)
        if not graphic or not graphic.get("strokes") or len(graphic.get("medians", [])) != len(graphic["strokes"]): raise SystemExit(f"graphisme invalide: {glyph}")
        pinyin = pinyin_corrections.get(glyph) or (entry[0] if entry else None)
        if not pinyin or not meanings: raise SystemExit(f"pinyin/définition caractère manquant: {glyph}")
        characters.append({"id": f"char-{ord(glyph):x}", "glyph": glyph, "level": hsk_level, "pinyin": pinyin, "meanings": meanings, "strokes": graphic["strokes"], "medians": graphic["medians"]})
    char_ids = {row["glyph"]: row["id"] for row in characters}

    vocabulary, ids = [], set()
    for row in words_source:
        hsk_level = level(row.get("levelName")); raw_word = row.get("word", "")
        if hsk_level is None or not raw_word: continue
        word = re.sub(r"\d+$", "", raw_word); entry = french.get(word); meanings = corrections.get(word) or (entry[1] if entry else None)
        identifier = f"vocab-hsk-{row['id']}"
        if identifier in ids: raise SystemExit(f"identifiant dupliqué: {identifier}")
        ids.add(identifier)
        if not row.get("pinyin") or not meanings: raise SystemExit(f"pinyin/définition mot manquant: {raw_word}")
        components = [char_ids[c] for c in word if HAN.fullmatch(c) and c in char_ids]
        verified_examples = [item for item in examples.get(word, []) if item.get("verified") is True and item.get("answer") == word and "___" in item.get("text", "")]
        vocabulary.append({"id": identifier, "hanzi": word, "level": hsk_level, "pinyin": row["pinyin"], "meanings": meanings, "components": components, "examples": verified_examples, "glossable": word not in non_glossable})
    unknown = sorted(non_glossable - {row["hanzi"] for row in vocabulary})
    if unknown: raise SystemExit(f"glossable.json vise des mots absents du catalogue: {' '.join(unknown)}")
    output = {"schemaVersion": 1, "sourceVersions": {name: hashlib.sha256(blob).hexdigest() for name, blob in blobs.items()}, "characters": characters, "vocabulary": vocabulary}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(characters)} caractères, {len(vocabulary)} mots dont {sum(1 for row in vocabulary if not row['glossable'])} non glossables, {args.output.stat().st_size / 1_000_000:.1f} Mo")

if __name__ == "__main__": main()
