#!/usr/bin/env python3
"""Build the complete, offline HSK 1–6 catalogue from pinned upstream formats."""
import argparse, hashlib, json, pathlib, re, urllib.request

LEVELS = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6}
HAN = re.compile(r"[\u3400-\u9fff]")
TONE_MARKS = {
    "ā": ("a", 1), "á": ("a", 2), "ǎ": ("a", 3), "à": ("a", 4),
    "ē": ("e", 1), "é": ("e", 2), "ě": ("e", 3), "è": ("e", 4),
    "ī": ("i", 1), "í": ("i", 2), "ǐ": ("i", 3), "ì": ("i", 4),
    "ō": ("o", 1), "ó": ("o", 2), "ǒ": ("o", 3), "ò": ("o", 4),
    "ū": ("u", 1), "ú": ("u", 2), "ǔ": ("u", 3), "ù": ("u", 4),
    "ǖ": ("v", 1), "ǘ": ("v", 2), "ǚ": ("v", 3), "ǜ": ("v", 4), "ü": ("v", 0),
    "ń": ("n", 2), "ň": ("n", 3), "ǹ": ("n", 4), "ḿ": ("m", 2), "ê": ("e", 0),
}

def read(source: str) -> bytes:
    path = pathlib.Path(source)
    if path.exists(): return path.read_bytes()
    with urllib.request.urlopen(source, timeout=90) as response: return response.read()

def level(name: str):
    match = re.search(r"([一二三四五六])级", name or "")
    return LEVELS.get(match.group(1)) if match else None

def canonical(pinyin: str):
    """Une lecture réduite à ce qui la distingue : ses lettres et la suite de ses tons.

    C'est ce qui permet de comparer les deux notations qui circulent — `da3` du dictionnaire et
    `dǎ` de la liste HSK sont la même lecture. Le ton neutre est absent de la suite, noté `5` ou
    pas noté du tout : `de5` doit rejoindre le `de` de la liste officielle.
    """
    letters, tones = [], []
    for character in pinyin.lower().replace("u:", "v"):
        mark = TONE_MARKS.get(character)
        if mark:
            letters.append(mark[0])
            if mark[1]: tones.append(mark[1])
        elif character in "12345":
            if character != "5": tones.append(int(character))
        elif "a" <= character <= "z": letters.append(character)
    return "".join(letters), tuple(tones)

def dictionary(data: bytes):
    """Les entrées CFDICT groupées par forme simplifiée, dans l'ordre du fichier.

    Une forme polyphonique en a **une par lecture**, et elles ne disent pas la même chose : 打
    est `da2` « douzaine » et `da3` « frapper ». N'en garder qu'une — la première venue, dont
    l'ordre dans le fichier ne doit rien à l'usage — mettait « douzaine » sur 打, « vrai » sur
    的, « véhicule » sous la lecture `ju1` sur 车. C'est [choose] qui tranche ensuite.
    """
    result = {}
    for raw in data.decode("utf-8-sig").splitlines():
        match = re.match(r"\S+\s+(\S+)\s+\[([^]]+)\]\s+/(.*)/$", raw.strip())
        if not match: continue
        simplified, pinyin, definitions = match.groups()
        meanings = []
        for definition in split_definitions(definitions):
            definition = classifier(definition)
            definition = re.sub(r"\(part\)", "particule", definition, flags=re.I)
            cleaned = re.sub(r"\s*\((?:n\.v\.|adj|adv|v|n|prop|expr|prép)[^)]*\)\s*", " ", definition, flags=re.I).strip(" ,;")
            if cleaned and cleaned not in meanings: meanings.append(cleaned)
        if meanings: result.setdefault(simplified, []).append((pinyin, meanings))
    return result

def split_definitions(definitions):
    """Les définitions d'une entrée, séparées par « / » — mais pas à l'intérieur d'une parenthèse.

    CFDICT écrit « (classif. pour certaines machines, grues/ordinateurs...) » : coupée sur chaque
    barre, la parenthèse devenait deux sens illisibles, l'un ouvert, l'autre fermé.
    """
    parts, depth, current = [], 0, []
    for character in definitions:
        if character == "/" and depth == 0:
            parts.append("".join(current)); current = []
            continue
        depth += {"(": 1, ")": -1}.get(character, 0)
        depth = max(depth, 0)
        current.append(character)
    parts.append("".join(current))
    return parts


def classifier(definition):
    """« (classif. pour les arbres) » devient « classificateur (pour les arbres) ».

    Réduite au seul mot « classificateur », la mention perdait ce qu'elle classe : 棵 et 趟
    portaient la même glose, et la reconnaissance offrait deux bonnes réponses.
    """
    match = re.search(r"\(classif\.?\s*", definition, flags=re.I)
    if not match: return definition
    depth, end = 1, match.end()
    while end < len(definition) and depth:
        depth += {"(": 1, ")": -1}.get(definition[end], 0)
        end += 1
    inner = definition[match.end():end - 1 if depth == 0 else end].strip(" :,;")
    label = f"classificateur ({inner})" if inner else "classificateur"
    return definition[:match.start()] + label + definition[end:]


def correction(corrections, hanzi, pinyin):
    """La correction d'un caractère ou d'un mot : celle de sa lecture d'abord, « 只|zhī ».

    Une correction indexée par la seule écriture vaut pour tous les homographes — 只 zhī,
    classificateur, et 只 zhǐ, « seulement » — ; la lecture permet de n'en viser qu'un.
    """
    return corrections.get(f"{hanzi}|{pinyin}") or corrections.get(hanzi)


def choose(candidates, readings):
    """L'entrée CFDICT dont la lecture est celle qu'enseigne le HSK, à défaut la première.

    Le pinyin et la définition sortent forcément **de la même entrée** : les dissocier
    redonnerait à 打 le sens de `da2` sous la lecture `da3`. Sans lecture officielle — un
    caractère qui n'est jamais un mot à lui seul et qu'aucune correction ne vise — on garde le
    comportement d'origine, faute de quoi trancher.

    `readings` est une liste de groupes, du plus prioritaire au moins prioritaire : un caractère
    polyphonique dont les deux lectures sont enseignées porte celle que l'apprenant rencontre en
    premier, 行 étant `xíng` au niveau 3 et `háng` au niveau 5. À l'intérieur d'un groupe, l'ordre
    du dictionnaire tranche — 谁 y est donné `shuí` puis `shéi`, et rien ne les départage.
    """
    if not candidates: return None
    for group in readings:
        match = next((entry for entry in candidates if canonical(entry[0]) in group), None)
        if match: return match
    # Une entrée en majuscule est un nom propre — 华 `Hua4` « Mont Hua », 论 `Lun2` « Analectes » :
    # le premier venu du dictionnaire, mais jamais le sens qu'on enseigne.
    return next((entry for entry in candidates if not entry[0][:1].isupper()), candidates[0])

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

    # Les lectures qu'enseigne le HSK, prises dans ses mots d'un seul caractère : la liste
    # officielle sait que 打 se lit `dǎ` là où le dictionnaire commence par `da2`. Les mots plus
    # longs ne sont pas exploités ici — rattacher une syllabe à son caractère demanderait de
    # découper le pinyin, ce qui n'est pas décidable de façon fiable ; les quelques caractères
    # qui ne sont jamais un mot à eux seuls se corrigent à la main dans pinyin.json.
    readings_of = {}
    for row in words_source:
        word = re.sub(r"\d+$", "", row.get("word", "")); hsk_level = level(row.get("levelName"))
        if len(word) != 1 or hsk_level is None or not row.get("pinyin"): continue
        by_level = readings_of.setdefault(word, {})
        by_level.setdefault(hsk_level, set()).update(canonical(part) for part in row["pinyin"].split("/"))

    # Le HSK publie **deux** listes de caractères par niveau, que le champ `type` distingue :
    # `1` = 认读, à reconnaître ; `2` = 书写, à écrire à la main. La seconde est un sous-ensemble
    # strict de la première et retarde d'un niveau au HSK 1 — ses 246 caractères ne sont demandés
    # à l'écrit qu'à partir du HSK 2, et pour 95 d'entre eux seulement.
    #
    # Les fusionner en un seul niveau, comme on l'a longtemps fait, revenait à faire tracer de
    # mémoire les 246 caractères du HSK 1 alors que le standard n'en demande aucun. On garde donc
    # les deux : `level` est le niveau de lecture — celui qui fait entrer le caractère dans le
    # programme — et `writeLevel` celui à partir duquel le tracé est exigé, absent quand il ne
    # l'est jamais.
    read_levels, write_levels = {}, {}
    for row in chars_source:
        match = re.fullmatch(r"HSK([1-6])", row.get("examLevelId", ""))
        if not match: continue
        target = write_levels if row.get("type") == "2" else read_levels
        target[row["word"]] = min(int(match.group(1)), target.get(row["word"], 9))
    # Un caractère qu'on demanderait à écrire avant de l'avoir fait lire n'aurait aucun sens, et
    # rendrait `level` faux. Le cas n'existe pas dans le standard ; on refuse de deviner s'il
    # apparaissait.
    early = sorted(g for g, l in write_levels.items() if l < read_levels.get(g, 9))
    if early: raise SystemExit(f"caractères à écrire avant d'être lus: {' '.join(early)}")
    characters = []
    for glyph, hsk_level in sorted(read_levels.items(), key=lambda pair: (pair[1], pair[0])):
        graphic = graphics.get(glyph); forced = pinyin_corrections.get(glyph)
        # Une correction de pinyin désigne aussi la définition : c'est le seul moyen de choisir
        # la bonne entrée pour un caractère que le HSK n'enseigne jamais isolément.
        by_level = readings_of.get(glyph, {})
        groups = [{canonical(forced)}] if forced else [by_level[key] for key in sorted(by_level)]
        entry = choose(french.get(glyph, []), groups)
        meanings = correction(corrections, glyph, forced or (entry[0] if entry else None)) or (entry[1] if entry else None)
        if not graphic or not graphic.get("strokes") or len(graphic.get("medians", [])) != len(graphic["strokes"]): raise SystemExit(f"graphisme invalide: {glyph}")
        pinyin = forced or (entry[0] if entry else None)
        if not pinyin or not meanings: raise SystemExit(f"pinyin/définition caractère manquant: {glyph}")
        characters.append({"id": f"char-{ord(glyph):x}", "glyph": glyph, "level": hsk_level, "writeLevel": write_levels.get(glyph), "pinyin": pinyin, "meanings": meanings, "strokes": graphic["strokes"], "medians": graphic["medians"]})
    char_ids = {row["glyph"]: row["id"] for row in characters}

    vocabulary, ids = [], set()
    for row in words_source:
        hsk_level = level(row.get("levelName")); raw_word = row.get("word", "")
        if hsk_level is None or not raw_word: continue
        word = re.sub(r"\d+$", "", raw_word)
        entry = choose(french.get(word, []), [{canonical(part) for part in (row.get("pinyin") or "").split("/")}])
        meanings = correction(corrections, word, row.get("pinyin")) or (entry[1] if entry else None)
        identifier = f"vocab-hsk-{row['id']}"
        if identifier in ids: raise SystemExit(f"identifiant dupliqué: {identifier}")
        ids.add(identifier)
        if not row.get("pinyin") or not meanings: raise SystemExit(f"pinyin/définition mot manquant: {raw_word}")
        components = [char_ids[c] for c in word if HAN.fullmatch(c) and c in char_ids]
        verified_examples = [item for item in examples.get(word, []) if item.get("verified") is True and item.get("answer") == word and "___" in item.get("text", "")]
        vocabulary.append({"id": identifier, "hanzi": word, "level": hsk_level, "pinyin": row["pinyin"], "meanings": meanings, "components": components, "examples": verified_examples, "glossable": word not in non_glossable})
    vocabulary, _ = merge_duplicates(vocabulary)
    unknown = sorted(non_glossable - {row["hanzi"] for row in vocabulary})
    if unknown: raise SystemExit(f"glossable.json vise des mots absents du catalogue: {' '.join(unknown)}")
    output = {"schemaVersion": 2, "sourceVersions": {name: hashlib.sha256(blob).hexdigest() for name, blob in blobs.items()}, "characters": characters, "vocabulary": vocabulary}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(characters)} caractères dont {sum(1 for row in characters if row['writeLevel'])} à écrire, {len(vocabulary)} mots dont {sum(1 for row in vocabulary if not row['glossable'])} non glossables, {args.output.stat().st_size / 1_000_000:.1f} Mo")

def merge_duplicates(vocabulary):
    """Fond les mots que rien ne distingue : même écriture, même lecture, mêmes sens.

    La liste officielle compte certains mots deux fois, à deux niveaux — 本 au HSK 1 comme
    classificateur, au HSK 5 comme « origine » —, mais le dictionnaire leur donne la même entrée :
    l'application en faisait deux cartes identiques, à apprendre deux fois. On garde celle du plus
    bas niveau, la première à ce niveau. Rend le vocabulaire et, pour chaque mot retiré, celui qui
    le remplace.
    """
    kept, merged = {}, {}
    for row in vocabulary:
        key = (row["hanzi"], row["pinyin"], json.dumps(row["meanings"], ensure_ascii=False))
        first = kept.get(key)
        if first is None or row["level"] < first["level"]:
            if first is not None:
                merged[first["id"]] = row["id"]
            kept[key] = row
        else:
            merged[row["id"]] = first["id"]
    survivors = {row["id"] for row in kept.values()}
    merged = {gone: _final(merged, gone) for gone in merged}
    return [row for row in vocabulary if row["id"] in survivors], merged


def _final(merged, identifier):
    while identifier in merged:
        identifier = merged[identifier]
    return identifier

if __name__ == "__main__": main()
