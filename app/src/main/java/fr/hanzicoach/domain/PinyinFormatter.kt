package fr.hanzicoach.domain

object PinyinFormatter {
    private val syllable = Regex("([A-Za-züÜvV:]+)([1-5])")
    private val marks = mapOf(
        'a' to "aāáǎà", 'e' to "eēéěè", 'i' to "iīíǐì",
        'o' to "oōóǒò", 'u' to "uūúǔù", 'ü' to "üǖǘǚǜ"
    )

    fun display(value: String): String = syllable.replace(value.replace("u:", "ü").replace('v', 'ü')) { match ->
        val letters = match.groupValues[1]
        val tone = match.groupValues[2].toInt()
        if (tone == 5) return@replace letters
        val lower = letters.lowercase()
        val index = when {
            'a' in lower -> lower.indexOf('a')
            'e' in lower -> lower.indexOf('e')
            "ou" in lower -> lower.indexOf('o')
            else -> lower.indexOfLast { it in "iouü" }
        }
        if (index < 0) letters else letters.replaceRange(index, index + 1, marks[lower[index]]!![tone].toString())
    }

    /** Le pinyin débarrassé de ses accents : `wài` redevient `wai`, `nǚ` redevient `nü`. */
    fun stripTones(value: String): String = value.map { character ->
        marks.entries.firstOrNull { (base, forms) -> character != base && character in forms }?.key ?: character
    }.joinToString("")

    /**
     * Pose un ton sur la syllabe où se trouve le curseur.
     *
     * C'est ce qui permet de répondre `wài` sans clavier accentué : on tape les lettres, on touche
     * le ton. La syllabe visée est celle que le curseur touche — la suite de lettres qui l'entoure,
     * bornée par tout ce qui n'est pas une lettre : une espace, ou un chiffre déjà tapé. Le curseur
     * étant en fin de texte tant qu'on écrit à la suite, un mot se compose syllabe par syllabe sans
     * rien avoir à viser ; mais **revenir en arrière corrige la syllabe qu'on désigne**, et c'est
     * tout l'intérêt. La dernière syllabe était seule reprise auparavant, quelle que soit la
     * position du curseur : replacer celui-ci sur `nǐ` pour rectifier son ton accentuait `hǎo`,
     * et le seul recours était d'effacer la fin de la réponse pour la retaper.
     *
     * Le ton neutre efface l'accent au lieu d'en poser un, ce qui donne aussi de quoi corriger une
     * frappe. Le curseur, lui, ne bouge pas tant que la syllabe garde sa longueur — poser un accent
     * n'en change pas le compte de lettres —, si bien qu'on reste là où l'on travaillait.
     */
    fun applyTone(value: String, tone: Int, cursor: Int = value.length): TonedInput {
        val position = cursor.coerceIn(0, value.length)
        var start = position
        while (start > 0 && value[start - 1].isLetter()) start--
        var end = position
        while (end < value.length && value[end].isLetter()) end++
        val syllable = stripTones(value.substring(start, end))
        if (syllable.isEmpty()) return TonedInput(value, position)
        val toned = display("$syllable$tone")
        return TonedInput(
            text = value.take(start) + toned + value.substring(end),
            cursor = if (toned.length == end - start) position else start + toned.length
        )
    }
}

/** Un champ de saisie de pinyin : son texte, et où s'y trouve le curseur. */
data class TonedInput(val text: String, val cursor: Int)
