package fr.hanzicoach.domain

import java.text.Normalizer

/** Verdict rendu sur une prononciation saisie au clavier. */
sealed interface PinyinVerdict {
    /** La syllabe et le ton sont bons. */
    data object Correct : PinyinVerdict

    /** Les syllabes sont bonnes, les tons non : l'erreur la plus utile à nommer. */
    data object WrongTone : PinyinVerdict

    /** Ce n'est pas la lecture attendue. */
    data object Wrong : PinyinVerdict
}

/**
 * Compare une prononciation saisie aux lectures attendues.
 *
 * Deux libertés sont laissées à la saisie, parce qu'aucune des deux ne dit quoi que ce soit de
 * ce qu'on cherche à mesurer :
 *
 * - **La forme du ton.** `wai4` et `wài` sont la même réponse ; on tape l'une avec un clavier
 *   ordinaire, l'autre avec un clavier qui accentue. Refuser la première obligerait à installer
 *   un clavier pour répondre, ce que cette carte veut justement éviter.
 * - **Le découpage.** `ni3 hao3`, `ni3hao3` et `nǐhǎo` sont la même réponse. Les espaces et les
 *   apostrophes de séparation ne sont pas de la langue, ce sont des conventions d'écriture.
 *
 * Rien d'autre n'est toléré. Le ton, en particulier, fait partie de la réponse : c'est la
 * compétence même que la carte mesure, et un `ma1` accepté pour `ma3` reviendrait à ne rien
 * demander du tout. Une réponse juste au ton près reçoit son propre verdict, parce que
 * l'apprenant a besoin de savoir laquelle des deux moitiés lui a manqué.
 *
 * **La finale rétroflexe s'écrit des deux façons.** Le catalogue officiel colle le 儿 à la syllabe
 * qui le précède — 哪儿 y est `nǎr`, 一点儿 `yìdiǎnr` — et donne au caractère 儿 seul la lecture `r`,
 * qui est celle du suffixe. Beaucoup de méthodes, et beaucoup de claviers, écrivent la syllabe en
 * toutes lettres : `nǎ'ér`, `yìdiǎnér`, `ér`. Ce sont deux notations du même son, pas deux
 * réponses, et l'application refusait la seconde — y compris sur la carte du caractère 儿, dont
 * `ér` est pourtant la seule forme qu'on prononce isolément. Les deux valent.
 *
 * Cela ne rend pas `er` interchangeable avec `r` partout : 二 reste `èr` et 女儿 reste `nǚ'ér`. La
 * finale rétroflexe est le seul endroit où un `r` termine une syllabe, ce qui la distingue sans
 * ambiguïté de la syllabe `er` elle-même.
 *
 * **Une exception, et une seule : 不 et 一.** Ces deux caractères changent de ton selon ce qui les
 * suit, et le catalogue officiel écrit le résultat de ce changement — 不客气 y est `bú kèqi`, 一点儿
 * y est `yìdiǎnr`. Or l'application enseigne 不 comme `bù` et 一 comme `yī` : elle refusait donc la
 * lecture qu'elle avait elle-même apprise, sans que le message d'erreur — « c'est le ton qui ne va
 * pas » — laisse deviner qu'il fallait appliquer une règle dont il n'a jamais été question. Les
 * deux formes valent, tant que le reste du mot est juste.
 */
object PinyinCheck {

    /**
     * Les tons qu'un caractère à sandhi peut recevoir : 不 se lit `bù` ou `bú`, 一 se lit `yī`,
     * `yí` ou `yì`. Hors de cette liste, un ton reste une erreur — `bǔ` n'existe pas plus qu'avant.
     */
    private val SANDHI = mapOf('不' to setOf(2, 4), '一' to setOf(1, 2, 4))

    /**
     * @param hanzi l'objet interrogé, s'il est connu. Il ne sert qu'à reconnaître un 不 ou un 一
     *   en tête de mot, seul endroit où le sandhi se produit dans le vocabulaire du programme.
     *   Isolé, le caractère n'a rien à sa suite qui puisse changer son ton : la carte 一 attend
     *   `yī` et rien d'autre, sans quoi elle n'interrogerait plus ce qu'elle enseigne.
     */
    fun check(accepted: List<String>, typed: String, hanzi: String = ""): PinyinVerdict {
        val answer = canonical(typed)
        if (answer.letters.isEmpty()) return PinyinVerdict.Wrong
        val sandhi = if (hanzi.length > 1) SANDHI[hanzi.first()] else null
        val forms = accepted.flatMap { spellings(canonical(it)) }
        return when {
            forms.any { it.matches(answer, sandhi) } -> PinyinVerdict.Correct
            forms.any { it.letters == answer.letters } -> PinyinVerdict.WrongTone
            else -> PinyinVerdict.Wrong
        }
    }

    /**
     * Les écritures qui valent pour une lecture : la sienne, et, quand elle finit sur une finale
     * rétroflexe, celle qui écrit le 儿 en toutes lettres.
     *
     * Un `r` ne termine une syllabe qu'en finale rétroflexe : le reconnaître ne demande donc rien
     * de plus que de l'exclure de la syllabe `er`, qui est un mot à elle seule — 二, 而, 耳 — et
     * n'a rien à voir. `nǎr` accepte ainsi `nǎ'ér` et `nǎ'er`, sans que 二 n'accepte `èr` écrit `r`.
     *
     * Deux formes développées, parce que les deux circulent : le suffixe se note au ton neutre
     * comme au deuxième, qui est celui du caractère isolé.
     */
    private fun spellings(form: Canonical): List<Canonical> {
        if (!form.letters.endsWith("r") || form.letters.endsWith("er")) return listOf(form)
        val spelled = form.letters.dropLast(1) + "er"
        return listOf(form, Canonical(spelled, form.tones), Canonical(spelled, form.tones + ER_TONE))
    }

    /** Le ton du 儿 écrit en toutes lettres : celui du caractère isolé, ér. */
    private const val ER_TONE = 2

    /**
     * Une prononciation réduite à ce qui la distingue : ses lettres, et la suite de ses tons.
     *
     * Séparer les deux évite d'avoir à découper le pinyin en syllabes, ce qui n'est pas décidable
     * de façon fiable sur une chaîne sans espaces — `bàba` ou `yìdiǎnr` n'en portent aucun. La
     * suite des tons se lit dans l'ordre où ils apparaissent, ce qui suffit à les apparier deux à
     * deux entre la réponse et le modèle.
     *
     * Le ton neutre est absent de cette suite, qu'il soit noté `5` ou pas noté du tout : les deux
     * notations circulent, et `guo5` du catalogue doit correspondre au `guo` que l'on tape.
     */
    private data class Canonical(val letters: String, val tones: List<Int>) {

        /**
         * Cette réponse dit la même chose que le modèle.
         *
         * `sandhiTones` est la liberté laissée à la **première** syllabe, et seulement à elle :
         * c'est là, et nulle part ailleurs dans le vocabulaire du programme, que 不 et 一 changent
         * de ton. Le nombre de tons doit rester le même de part et d'autre — donner un ton à une
         * syllabe neutre reste une erreur, `bù kè qì` n'est toujours pas `bú kèqi`.
         */
        fun matches(answer: Canonical, sandhiTones: Set<Int>?): Boolean {
            if (letters != answer.letters || tones.size != answer.tones.size) return false
            if (sandhiTones == null || tones.isEmpty()) return tones == answer.tones
            return answer.tones[0] in sandhiTones &&
                tones.subList(1, tones.size) == answer.tones.subList(1, answer.tones.size)
        }
    }

    private val TONE_MARKS = mapOf(
        'ā' to ('a' to 1), 'á' to ('a' to 2), 'ǎ' to ('a' to 3), 'à' to ('a' to 4),
        'ē' to ('e' to 1), 'é' to ('e' to 2), 'ě' to ('e' to 3), 'è' to ('e' to 4),
        'ī' to ('i' to 1), 'í' to ('i' to 2), 'ǐ' to ('i' to 3), 'ì' to ('i' to 4),
        'ō' to ('o' to 1), 'ó' to ('o' to 2), 'ǒ' to ('o' to 3), 'ò' to ('o' to 4),
        'ū' to ('u' to 1), 'ú' to ('u' to 2), 'ǔ' to ('u' to 3), 'ù' to ('u' to 4),
        'ǖ' to ('v' to 1), 'ǘ' to ('v' to 2), 'ǚ' to ('v' to 3), 'ǜ' to ('v' to 4),
        'ü' to ('v' to 0)
    )

    private fun canonical(value: String): Canonical {
        val letters = StringBuilder()
        val tones = mutableListOf<Int>()
        // La forme composée d'abord : un `à` peut arriver en un caractère ou en deux — la lettre
        // puis l'accent —, et certains claviers ne produisent que la seconde forme. L'accent isolé
        // n'étant pas une lettre, il était purement et simplement ignoré, si bien qu'une réponse
        // accentuée passait pour une réponse sans ton.
        //
        // « u: » est la façon d'écrire ü sur un clavier qui ne l'a pas ; « v » l'est aussi, et
        // c'est celle vers laquelle les deux se ramènent.
        val composed = Normalizer.normalize(value, Normalizer.Form.NFC)
        for (character in composed.lowercase().replace("u:", "v")) {
            val mark = TONE_MARKS[character]
            when {
                mark != null -> {
                    letters.append(mark.first)
                    if (mark.second > 0) tones += mark.second
                }
                character in '1'..'5' -> if (character != '5') tones += character - '0'
                character in 'a'..'z' -> letters.append(character)
                // Espaces, apostrophes, tirets : de la mise en forme, jamais de la langue.
            }
        }
        return Canonical(letters.toString(), tones)
    }
}
