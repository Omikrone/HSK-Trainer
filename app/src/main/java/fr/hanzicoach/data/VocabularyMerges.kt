package fr.hanzicoach.data

/**
 * Les mots fondus dans un autre, et celui qui les remplace.
 *
 * La liste officielle compte certains mots deux fois, à deux niveaux — 本 au HSK 1 et au HSK 5 —,
 * que le dictionnaire décrit à l'identique : l'application en faisait deux cartes pareilles, à
 * apprendre deux fois. Le catalogue n'en garde plus qu'un (voir `merge_duplicates` dans
 * `tools/sync_catalog.py`), et ce qui avait déjà été travaillé sur l'autre lui est reporté — par
 * la migration de la base comme par l'import d'une sauvegarde antérieure.
 */
object VocabularyMerges {
    val replacedBy: Map<String, String> = mapOf(
        "vocab-hsk-336" to "vocab-hsk-33",
        "vocab-hsk-358" to "vocab-hsk-357",
        "vocab-hsk-660" to "vocab-hsk-350",
        "vocab-hsk-683" to "vocab-hsk-82",
        "vocab-hsk-966" to "vocab-hsk-486",
        "vocab-hsk-1147" to "vocab-hsk-334",
        "vocab-hsk-1473" to "vocab-hsk-111",
        "vocab-hsk-1647" to "vocab-hsk-1646",
        "vocab-hsk-2040" to "vocab-hsk-10",
        "vocab-hsk-2066" to "vocab-hsk-311",
        "vocab-hsk-2083" to "vocab-hsk-544",
        "vocab-hsk-2133" to "vocab-hsk-2132",
        "vocab-hsk-2767" to "vocab-hsk-403",
        "vocab-hsk-2826" to "vocab-hsk-2825",
        "vocab-hsk-2998" to "vocab-hsk-1650",
        "vocab-hsk-3184" to "vocab-hsk-1771",
        "vocab-hsk-3195" to "vocab-hsk-218",
        "vocab-hsk-3757" to "vocab-hsk-1078",
        "vocab-hsk-4007" to "vocab-hsk-2369",
        "vocab-hsk-4013" to "vocab-hsk-635",
        "vocab-hsk-4342" to "vocab-hsk-4341",
        "vocab-hsk-4451" to "vocab-hsk-4450",
        "vocab-hsk-4769" to "vocab-hsk-2989",
        "vocab-hsk-4854" to "vocab-hsk-3098",
        "vocab-hsk-5294" to "vocab-hsk-3499"
    )

    /** L'identifiant sous lequel le catalogue connaît désormais cet objet. */
    fun current(itemId: String): String = replacedBy[itemId] ?: itemId
}
