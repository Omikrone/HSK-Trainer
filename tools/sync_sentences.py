#!/usr/bin/env python3
"""Fabrique le corpus de phrases à trou à partir des exports Tatoeba.

L'export apparié `cmn-fra_sentences.tsv` **n'existe pas** : il faut joindre trois fichiers, les
phrases chinoises, les françaises et la table de liens. Le reste du traitement sert à n'en garder
que ce qui est jouable — une phrase dont un seul mot dépasse le niveau visé n'apprend rien, elle
décourage.

Le fichier produit est destiné à être relu et commité, comme `catalog-v1.json` : la génération
demande le réseau et `opencc-python-reimplemented`, la compilation de la base non.
"""
import argparse
import bz2
import hashlib
import json
import pathlib
import re
import unicodedata
import urllib.request

HAN = re.compile(r"[㐀-鿿]")

# Une phrase contenant des lettres latines ou des chiffres n'est pas traçable au clavier chinois
# et fausserait la comparaison de la réponse (我是Tom Hunter。).
FOREIGN = re.compile(r"[A-Za-z0-9Ａ-Ｚａ-ｚ０-９]")


def read(source: str) -> bytes:
    path = pathlib.Path(source)
    data = path.read_bytes() if path.exists() else urllib.request.urlopen(source, timeout=300).read()
    return bz2.decompress(data) if data[:3] == b"BZh" else data


def rows(blob: bytes):
    for line in blob.decode("utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) >= 2:
            yield parts


def simplify(sentences):
    """Convertit le traditionnel en simplifié.

    Un quart des phrases chinoises de Tatoeba est en caractères traditionnels ; sans cette étape
    elles échouent toutes au filtre du catalogue, qui ne connaît que le simplifié. L'import est
    local à la fonction pour que la compilation de la base et les tests n'aient pas à dépendre
    d'opencc.
    """
    from opencc import OpenCC

    converter = OpenCC("t2s")
    return {key: converter.convert(text) for key, text in sentences.items()}


def clean(text):
    """Retire les caractères de mise en forme invisibles (espace sans chasse, trait d'union
    conditionnel) : ils ne se voient pas, ne se tapent pas, et décalaient le trou de la phrase."""
    return "".join(c for c in text if unicodedata.category(c) != "Cf").strip()


def vocabulary_index(catalog):
    """Les mots du catalogue par leur écriture, l'homographe du plus bas niveau en premier.

    Plusieurs entrées s'écrivent pareil — 看 kàn au HSK 1 et 看 kān au HSK 5, 会, 点, 还… Indexées
    telles quelles, c'était la dernière lue qui gagnait : toutes les phrases contenant 看
    l'attribuaient au HSK 5 et ne se débloquaient qu'une fois ce mot-là appris. Faute de savoir
    laquelle des lectures la phrase emploie, on retient celle qu'un apprenant rencontre d'abord,
    qui est aussi de loin la plus courante.
    """
    words = {}
    for entry in catalog["vocabulary"]:
        known = words.get(entry["hanzi"])
        if known is None or entry["level"] < known["level"]:
            words[entry["hanzi"]] = entry
    return words


def bare(text):
    """La phrase réduite à ses caractères chinois, ce par quoi deux phrases sont la même.

    Tatoeba contient la même phrase plusieurs fois, à la ponctuation près : 我很想你。 et 我很想你！
    y sont deux entrées, avec deux identifiants et parfois deux traductions. Pour l'application ce
    sont deux cartes identiques, débloquées par les mêmes mots — donc introduites le même jour, et
    revenant ensuite aux mêmes échéances. On en garde une seule.
    """
    return "".join(HAN.findall(text))


def segment(text, words, characters, longest):
    """Découpe la phrase en unités du catalogue, par plus longue correspondance.

    Le filtre porte sur les **mots** et non sur les caractères : 我得到了一个好的工作机会 n'emploie
    que des caractères du HSK 1, mais 得到 et 机会 sont très au-delà — c'est la segmentation en mots
    qui donne son vrai niveau à la phrase.

    Un caractère qu'aucun mot du catalogue ne recouvre est accepté pour lui-même s'il est au
    programme, et compte alors à son propre niveau. Le refuser coûterait 3 467 phrases sur les
    19 291 du corpus, pour des caractères comme 没 ou 孩 que le HSK enseigne sans en faire des mots
    autonomes. Rendu `None` si le caractère est hors du programme.
    """
    found = []
    index = 0
    while index < len(text):
        if not HAN.match(text[index]):
            index += 1
            continue
        for size in range(min(longest, len(text) - index), 0, -1):
            entry = words.get(text[index:index + size])
            if entry:
                found.append((entry, index, size))
                index += size
                break
        else:
            entry = characters.get(text[index])
            if entry is None:
                return None
            found.append((entry, index, 1))
            index += 1
    return found


def choose_blank(found, level):
    """Choisit le mot à masquer : au niveau propre de la phrase, et sans double ailleurs.

    Masquer un mot d'un niveau inférieur ferait une question triviale ; masquer un mot qui
    reparaît plus loin dans la phrase donnerait la réponse à côté du trou. Le trou porte toujours
    sur un mot, jamais sur un caractère isolé rattrapé par la segmentation : c'est un état de
    vocabulaire qui décide si la phrase est jouable.
    """
    vocabulary = [item for item in found if item[0]["id"].startswith("vocab-")]
    if not vocabulary:
        return None
    counts = {}
    for entry, _, _ in vocabulary:
        counts[entry["id"]] = counts.get(entry["id"], 0) + 1
    at_level = [item for item in vocabulary if item[0]["level"] == level]
    unique = [item for item in vocabulary if counts[item[0]["id"]] == 1]
    # Par ordre de préférence : au niveau de la phrase et sans double, sans double à n'importe
    # quel niveau, au niveau de la phrase, puis n'importe lequel. Un mot d'un niveau inférieur
    # fait une question plus facile, mais un mot qui reparaît en clair à côté du trou n'en fait
    # plus aucune — et si le niveau de la phrase vient d'un caractère isolé, aucun mot n'y est.
    pool = ([item for item in at_level if counts[item[0]["id"]] == 1] or unique or at_level
            or [max(vocabulary, key=lambda item: item[0]["level"])])
    # Le mot le plus long porte le plus d'information ; à longueur égale, le premier venu, pour
    # que la sortie ne dépende pas de l'ordre de parcours.
    return max(pool, key=lambda item: (item[2], -item[1]))


def build(links_blob, cmn_blob, fra_blob, catalog):
    french = {row[0]: row[2] for row in rows(fra_blob) if len(row) >= 3}
    chinese = {row[0]: row[2] for row in rows(cmn_blob) if len(row) >= 3}

    # Une phrase peut avoir plusieurs traductions : on retient la première par identifiant, pour
    # que deux exécutions du script donnent le même fichier.
    translation = {}
    for row in rows(links_blob):
        source, target = row[0], row[1]
        if source in chinese and target in french:
            if source not in translation or target < translation[source]:
                translation[source] = target

    linked = {key: chinese[key] for key in translation}
    converted = simplify(linked)

    words = vocabulary_index(catalog)
    characters = {entry["glyph"]: entry for entry in catalog["characters"]}
    longest = max(len(hanzi) for hanzi in words)

    sentences = []
    counts = {"liées": len(linked), "converties": sum(1 for k in linked if converted[k] != linked[k])}
    rejected = {"caractères étrangers": 0, "déjà vue": 0, "hors catalogue": 0, "trop courte": 0,
                "sans mot": 0}
    seen = set()

    for key in sorted(translation, key=int):
        text = clean(converted[key])
        if FOREIGN.search(text):
            rejected["caractères étrangers"] += 1
            continue
        # Le parcours suit l'identifiant Tatoeba croissant : c'est donc la plus ancienne entrée
        # qu'on garde, et deux exécutions retiennent la même.
        if bare(text) in seen:
            rejected["déjà vue"] += 1
            continue
        seen.add(bare(text))
        sentence = annotate(f"sent-{key}", text, clean(french[translation[key]]), words, characters, longest)
        if isinstance(sentence, str):
            rejected[sentence] += 1
            continue
        sentences.append(sentence)
    return sentences, counts, rejected


def annotate(identifier, text, translation, words, characters, longest):
    """La phrase jouable, ou la raison de son refus."""
    found = segment(text, words, characters, longest)
    if found is None:
        return "hors catalogue"
    # Une seule unité ferait un trou de la taille de la phrase : il n'y aurait plus de
    # contexte, donc plus d'exercice.
    if len(found) < 2:
        return "trop courte"
    level = max(entry["level"] for entry, _, _ in found)
    chosen = choose_blank(found, level)
    if chosen is None:
        return "sans mot"
    blank, start, size = chosen
    return {
        "id": identifier,
        "hanzi": text,
        "french": translation,
        "level": level,
        "blankVocabId": blank["id"],
        "blankStart": start,
        "blankLength": size,
        # Caractères et mots mêlés : c'est ce que la phrase demande de connaître pour être
        # lisible, et l'application les désigne des deux côtés par le même `itemId`.
        "items": [entry["id"] for entry, _, _ in found],
    }


def rebuild(existing, catalog):
    """Réannote un corpus déjà extrait contre le catalogue, sans rien retélécharger.

    La segmentation, le niveau et le trou ne dépendent que du texte de la phrase et du
    catalogue : quand c'est la façon de les calculer qui change, le texte déjà retenu suffit, et
    la régénération n'a besoin ni du réseau ni d'opencc. Une phrase que le catalogue ne permet
    plus de jouer est écartée.
    """
    words = vocabulary_index(catalog)
    characters = {entry["glyph"]: entry for entry in catalog["characters"]}
    longest = max(len(hanzi) for hanzi in words)
    sentences = []
    for row in existing["sentences"]:
        sentence = annotate(row["id"], clean(row["hanzi"]), clean(row["french"]), words, characters, longest)
        if not isinstance(sentence, str):
            sentences.append(sentence)
    return {**existing, "sentences": sentences}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--links", default="https://downloads.tatoeba.org/exports/per_language/cmn/cmn-fra_links.tsv.bz2")
    parser.add_argument("--chinese", default="https://downloads.tatoeba.org/exports/per_language/cmn/cmn_sentences.tsv.bz2")
    parser.add_argument("--french", default="https://downloads.tatoeba.org/exports/per_language/fra/fra_sentences.tsv.bz2")
    parser.add_argument("--catalog", default="data/catalog-v1.json", type=pathlib.Path)
    parser.add_argument("--output", required=True, type=pathlib.Path)
    parser.add_argument("--rebuild", action="store_true",
                        help="réannoter le corpus déjà présent dans --output, sans télécharger")
    args = parser.parse_args()

    if args.rebuild:
        catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
        existing = json.loads(args.output.read_text(encoding="utf-8"))
        output = rebuild(existing, catalog)
        args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
        print(f"{len(output['sentences'])} phrases réannotées sur {len(existing['sentences'])}")
        return

    blobs = {name: read(value) for name, value in
             (("links", args.links), ("chinese", args.chinese), ("french", args.french))}
    catalog = json.loads(args.catalog.read_text(encoding="utf-8"))
    sentences, counts, rejected = build(blobs["links"], blobs["chinese"], blobs["french"], catalog)

    output = {
        "schemaVersion": 1,
        "sourceVersions": {name: hashlib.sha256(blob).hexdigest() for name, blob in blobs.items()},
        "sentences": sentences,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    by_level = {}
    for row in sentences:
        by_level[row["level"]] = by_level.get(row["level"], 0) + 1
    print(", ".join(f"{label} : {value}" for label, value in counts.items()))
    print("rejetées — " + ", ".join(f"{label} : {value}" for label, value in rejected.items()))
    print(f"{len(sentences)} phrases retenues, " + " ".join(f"HSK{level} : {by_level.get(level, 0)}" for level in range(1, 7)))


if __name__ == "__main__":
    main()
