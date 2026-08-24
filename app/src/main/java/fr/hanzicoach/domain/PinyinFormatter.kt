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
     * Pose un ton sur la syllabe en cours de saisie.
     *
     * C'est ce qui permet de répondre `wài` sans clavier accentué : on tape les lettres, on touche
     * le ton. Seule la dernière syllabe est reprise — celle qui suit le dernier caractère qui n'est
     * pas une lettre —, si bien qu'un mot se compose syllabe par syllabe sans jamais revenir en
     * arrière. Le ton neutre efface l'accent au lieu d'en poser un, ce qui donne aussi de quoi
     * corriger une frappe.
     */
    fun applyTone(value: String, tone: Int): String {
        val start = value.indexOfLast { !it.isLetter() } + 1
        val syllable = stripTones(value.substring(start))
        if (syllable.isEmpty()) return value
        return value.take(start) + display("$syllable$tone")
    }
}
