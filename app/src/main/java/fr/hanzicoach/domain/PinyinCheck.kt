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
 */
object PinyinCheck {

    fun check(accepted: List<String>, typed: String): PinyinVerdict {
        val answer = canonical(typed)
        if (answer.letters.isEmpty()) return PinyinVerdict.Wrong
        val forms = accepted.map(::canonical)
        return when {
            forms.any { it == answer } -> PinyinVerdict.Correct
            forms.any { it.letters == answer.letters } -> PinyinVerdict.WrongTone
            else -> PinyinVerdict.Wrong
        }
    }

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
    private data class Canonical(val letters: String, val tones: List<Int>)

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
