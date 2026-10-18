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
        when {
            index >= 0 -> letters.replaceRange(index, index + 1, marks[lower[index]]!![tone].toString())
            // 嗯 `ǹg` n'a pas de voyelle : le ton se pose sur la nasale, et faute de cette règle
            // le pavé ne pouvait rien poser du tout.
            lower.startsWith("n") -> NASAL[tone] + letters.drop(1)
            else -> letters
        }
    }

    /**
     * La nasale syllabique tonée. Le premier ton n'a pas de forme précomposée, et un accent
     * combinant changerait la longueur du texte, dont le pavé a besoin pour placer le curseur :
     * 嗯 ne se lit d'ailleurs qu'aux trois autres.
     */
    private val NASAL = listOf("n", "n", "ń", "ň", "ǹ")

    /** Le pinyin débarrassé de ses accents : `wài` redevient `wai`, `nǚ` redevient `nü`. */
    fun stripTones(value: String): String = value.map { character ->
        if (character in "ńňǹ") return@map 'n'
        marks.entries.firstOrNull { (base, forms) -> character != base && character in forms }?.key ?: character
    }.joinToString("")

    /**
     * Pose un ton sur la syllabe où se trouve le curseur.
     *
     * C'est ce qui permet de répondre `wài` sans clavier accentué : on tape les lettres, on touche
     * le ton. La syllabe visée est celle que le curseur touche, et c'est une **syllabe** de pinyin,
     * pas la suite de lettres qui l'entoure. La différence est tout sauf théorique : `kànjian` est
     * une seule suite de lettres et deux syllabes, si bien que toucher le 4e ton après avoir tapé
     * `jian` reprenait le mot entier et déplaçait l'accent de `kàn` au lieu d'en poser un second.
     * Aucun mot de deux syllabes n'était acceptable au pavé — 看见, 汉语 et 房间 étaient refusés quoi
     * qu'on tape, faute d'avoir jamais pu porter leurs deux tons à la fois.
     *
     * Le curseur étant en fin de texte tant qu'on écrit à la suite, un mot se compose syllabe par
     * syllabe sans rien avoir à viser ; mais **revenir en arrière corrige la syllabe qu'on
     * désigne**, et c'est tout l'intérêt.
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
        val written = value.substring(start, end)
        val bare = stripTones(written)
        if (bare.isEmpty()) return TonedInput(value, position)
        // Le découpage est indulgent : la réponse est en cours de frappe, et une syllabe encore
        // incomplète ne doit pas renvoyer l'accent sur celle d'avant (voir [PinyinSyllables]).
        val syllables = PinyinSyllables.splitLeniently(bare.lowercase().replace('ü', 'v'))
        // La lettre qui précède le curseur désigne la syllabe : posé au milieu de `wai`, il vise
        // encore `wai` et non une syllabe `w`.
        val letter = (position - start - 1).coerceAtLeast(0)
        val found = syllables.firstOrNull { letter in it } ?: syllables.last()
        val target = afterToned(written, bare, found, letter) ?: found
        // Une syllabe détachée de la précédente qui commence par une voyelle prend l'apostrophe
        // que l'orthographe exige : `nǚ'ér`, `xī'ān`.
        val apostrophe = if (target != found && bare[target.start].lowercaseChar() in "aoe") "'" else ""
        val toned = apostrophe + display(bare.substring(target.start, target.end) + tone)
        return TonedInput(
            text = value.take(start) + written.take(target.start) + toned +
                written.substring(target.end) + value.substring(end),
            cursor = if (toned.length == target.length) position else start + target.start + toned.length
        )
    }

    /**
     * La syllabe tapée **après** une syllabe déjà tonée, quand les deux, collées, en forment une
     * seule : `nǚ` suivi de `er` donne les lettres `nver`, que le découpage lit `nve` + finale
     * rétroflexe ; `jī` suivi de `e` donne `jie`. La syllabe visée englobait alors la précédente,
     * et la réaccentuer depuis les lettres nues effaçait le premier ton — 女儿, 饥饿, 图案 et 余额
     * étaient impossibles au pavé sans taper d'apostrophe.
     *
     * Un accent déjà posé avant la lettre visée dit où la syllabe précédente s'arrête : on coupe
     * au plus tôt après lui, là où le début forme une syllabe et la suite aussi. Rien ne change si
     * l'on retouche la syllabe accentuée elle-même — `wài` devenant `wǎi` —, puisque rien ne s'y
     * laisse alors couper en deux syllabes.
     */
    private fun afterToned(
        written: String,
        bare: String,
        found: PinyinSyllables.Syllable,
        letter: Int
    ): PinyinSyllables.Syllable? {
        val accent = (found.start until letter).firstOrNull { written[it] != bare[it] } ?: return null
        val lower = bare.lowercase().replace('ü', 'v')
        for (cut in accent + 1..letter) {
            val head = PinyinSyllables.split(lower.substring(found.start, cut))
            val tail = PinyinSyllables.split(lower.substring(cut, found.end))
            if (head?.size == 1 && !tail.isNullOrEmpty()) return PinyinSyllables.Syllable(cut, found.end)
        }
        return null
    }
}

/** Un champ de saisie de pinyin : son texte, et où s'y trouve le curseur. */
data class TonedInput(val text: String, val cursor: Int)
