package fr.hanzicoach.domain

import java.io.Serializable
import java.text.Normalizer

/** Verdict rendu sur une prononciation saisie au clavier. */
sealed interface PinyinVerdict : Serializable {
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
 * **Chaque ton est rendu à sa syllabe.** Les tons se comparaient dans l'ordre où ils
 * apparaissent, sans savoir laquelle des syllabes chacun marque : `xiānsheng` et `xiansheng1`
 * donnaient tous deux la liste `[1]`, si bien qu'inverser les tons de 先生 passait pour juste. Le
 * modèle est donc découpé en syllabes (voir [PinyinSyllables]) et chaque ton saisi est rattaché à
 * celle qui porte sa lettre — l'accent à la voyelle qu'il coiffe, le chiffre à la syllabe qu'il
 * termine. Deux tons dans la même syllabe, ou une syllabe laissée nue quand le modèle en attend
 * un, sont des erreurs de ton comme les autres.
 *
 * Une lecture que le découpage ne sait pas lire — l'inventaire des syllabes est celui du
 * mandarin, pas celui des noms propres — retombe sur la comparaison par ordre : mieux vaut la
 * tolérance d'avant que refuser une réponse juste.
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
        val forms = accepted.flatMap { variants(it) }.flatMap { spellings(reading(canonical(it))) }
        return when {
            forms.any { it.matches(answer, sandhi) } -> PinyinVerdict.Correct
            forms.any { it.letters == answer.letters } -> PinyinVerdict.WrongTone
            else -> PinyinVerdict.Wrong
        }
    }

    /**
     * Les lectures qu'une entrée du catalogue réunit : 谁 y est `shéi/shuí`, 熟 `shú/shóu`. La
     * barre sépare deux prononciations admises, pas deux syllabes : lue comme une frontière, elle
     * faisait du modèle un mot de deux syllabes, `sheishui`, que seule la saisie littérale de la
     * double lecture pouvait égaler.
     */
    private fun variants(reading: String): List<String> =
        reading.split('/').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Une lecture attendue : ses lettres, ses syllabes, et le ton de chacune.
     *
     * `syllables` est nul quand le découpage a échoué ; `tones` est alors la simple suite des tons
     * dans l'ordre, et la comparaison redevient celle d'avant.
     */
    private class Reading(
        val letters: String,
        val tones: List<Int>,
        val syllables: List<PinyinSyllables.Syllable>?
    ) {

        /**
         * Cette réponse dit la même chose que ce modèle.
         *
         * `sandhiTones` est la liberté laissée à la **première** syllabe, et seulement à elle :
         * c'est là, et nulle part ailleurs dans le vocabulaire du programme, que 不 et 一 changent
         * de ton.
         */
        fun matches(answer: Canonical, sandhiTones: Set<Int>?): Boolean {
            if (letters != answer.letters) return false
            val given = answer.tonesPer(syllables) ?: return false
            if (given.size != tones.size) return false
            return tones.indices.all { index ->
                if (index == 0 && sandhiTones != null && tones.isNotEmpty()) given[0] in sandhiTones
                else given[index] == tones[index]
            }
        }
    }

    /** Le modèle, découpé en syllabes quand il se laisse découper. */
    private fun reading(form: Canonical): Reading {
        val syllables = PinyinSyllables.split(form.letters, form.breaks)
            ?: return Reading(form.letters, form.marks.map { it.tone }, null)
        val tones = form.tonesPer(syllables)
            ?: return Reading(form.letters, form.marks.map { it.tone }, null)
        return Reading(form.letters, tones, syllables)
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
    private fun spellings(reading: Reading): List<Reading> {
        val syllables = reading.syllables ?: return legacySpellings(reading)
        val last = syllables.lastOrNull() ?: return listOf(reading)
        val text = reading.letters.substring(last.start, last.end)
        if (!last.erhua && text != SUFFIX) return listOf(reading)
        // Le suffixe seul — la lecture que le catalogue donne au caractère 儿 — n'a pas de syllabe
        // porteuse à garder ; ailleurs, c'est le `r` final qu'on détache.
        val base = if (last.erhua) text.dropLast(1) else ""
        val letters = reading.letters.take(last.start) + base + "er"
        val head = syllables.dropLast(1)
        val headTones = reading.tones.dropLast(1)
        val carrier = if (base.isEmpty()) null
        else PinyinSyllables.Syllable(last.start, last.start + base.length)
        val erStart = last.start + base.length
        val spelled = head + listOfNotNull(carrier) + PinyinSyllables.Syllable(erStart, erStart + 2)
        val tones = headTones + listOfNotNull(reading.tones.lastOrNull().takeIf { carrier != null })
        return listOf(
            reading,
            Reading(letters, tones + 0, spelled),
            Reading(letters, tones + ER_TONE, spelled)
        )
    }

    /** Le même développement, pour une lecture que le découpage n'a pas su lire. */
    private fun legacySpellings(reading: Reading): List<Reading> {
        if (!reading.letters.endsWith("r") || reading.letters.endsWith("er")) return listOf(reading)
        val spelled = reading.letters.dropLast(1) + "er"
        return listOf(
            reading,
            Reading(spelled, reading.tones, null),
            Reading(spelled, reading.tones + ER_TONE, null)
        )
    }

    /** Le ton du 儿 écrit en toutes lettres : celui du caractère isolé, ér. */
    private const val ER_TONE = 2

    /** La finale rétroflexe, telle que le catalogue l'écrit : collée, et seule pour le caractère. */
    private const val SUFFIX = "r"

    /**
     * Une prononciation réduite à ce qui la distingue : ses lettres, les tons avec la lettre que
     * chacun marque, et les frontières de syllabe que l'écriture donne explicitement.
     *
     * Le ton neutre est absent, qu'il soit noté `5` ou pas noté du tout : les deux notations
     * circulent, et `guo5` du catalogue doit correspondre au `guo` que l'on tape.
     *
     * Les frontières ne servent qu'à lire le **modèle** : une espace ou une apostrophe y tranche
     * ce que l'orthographe laisserait ambigu — `xī'ān` n'est pas `xian`. Celles de la réponse sont
     * ignorées, parce qu'elles ne sont pas de la langue : `ni3hao3` vaut `nǐ hǎo`.
     */
    private data class Canonical(
        val letters: String,
        val marks: List<Mark>,
        val breaks: Set<Int>
    ) {
        /**
         * Le ton de chaque syllabe, ou `null` si cette saisie ne s'y range pas — deux tons dans la
         * même syllabe, ou un ton qui ne tombe dans aucune.
         */
        fun tonesPer(syllables: List<PinyinSyllables.Syllable>?): List<Int>? {
            if (syllables == null) return marks.map { it.tone }
            val tones = MutableList(syllables.size) { 0 }
            for (mark in marks) {
                val index = syllables.indexOfFirst { mark.at in it }
                if (index < 0 || tones[index] != 0) return null
                tones[index] = mark.tone
            }
            return tones
        }
    }

    /** Un ton, et le rang de la lettre qu'il marque. */
    private data class Mark(val tone: Int, val at: Int)

    private val TONE_MARKS = mapOf(
        'ā' to ('a' to 1), 'á' to ('a' to 2), 'ǎ' to ('a' to 3), 'à' to ('a' to 4),
        'ē' to ('e' to 1), 'é' to ('e' to 2), 'ě' to ('e' to 3), 'è' to ('e' to 4),
        'ī' to ('i' to 1), 'í' to ('i' to 2), 'ǐ' to ('i' to 3), 'ì' to ('i' to 4),
        'ō' to ('o' to 1), 'ó' to ('o' to 2), 'ǒ' to ('o' to 3), 'ò' to ('o' to 4),
        'ū' to ('u' to 1), 'ú' to ('u' to 2), 'ǔ' to ('u' to 3), 'ù' to ('u' to 4),
        'ǖ' to ('v' to 1), 'ǘ' to ('v' to 2), 'ǚ' to ('v' to 3), 'ǜ' to ('v' to 4),
        'ü' to ('v' to 0),
        // La nasale syllabique de 嗯 `ǹg`, seule syllabe du programme sans voyelle. Ignorée, elle
        // réduisait le modèle à la lettre `g` : `ng4` était refusé, `g` accepté.
        'ń' to ('n' to 2), 'ň' to ('n' to 3), 'ǹ' to ('n' to 4)
    )

    private fun canonical(value: String): Canonical {
        val letters = StringBuilder()
        val marks = mutableListOf<Mark>()
        val breaks = mutableSetOf<Int>()
        // La forme composée d'abord : un `à` peut arriver en un caractère ou en deux — la lettre
        // puis l'accent —, et certains claviers ne produisent que la seconde forme. L'accent isolé
        // n'étant pas une lettre, il était purement et simplement ignoré, si bien qu'une réponse
        // accentuée passait pour une réponse sans ton.
        //
        // « u: » est la façon d'écrire ü sur un clavier qui ne l'a pas ; « v » l'est aussi, et
        // c'est celle vers laquelle les deux se ramènent.
        //
        // La compatibilité aussi : un clavier chinois resté en pleine chasse écrit `ｎｉ３`, qui
        // n'est pas une autre réponse que `ni3`. NFKC le ramène à l'ASCII et compose les accents
        // comme NFC.
        val composed = Normalizer.normalize(value, Normalizer.Form.NFKC)
        for (character in composed.lowercase().replace("u:", "v")) {
            val mark = TONE_MARKS[character]
            when {
                mark != null -> {
                    if (mark.second > 0) marks += Mark(mark.second, letters.length)
                    letters.append(mark.first)
                }
                // Le chiffre suit la syllabe qu'il note : il marque donc sa dernière lettre, et
                // termine la syllabe — `xin1nian2` porte ses deux frontières avec ses deux tons.
                character in '1'..'5' -> {
                    if (letters.isEmpty()) continue
                    if (character != '5') marks += Mark(character - '0', letters.length - 1)
                    breaks += letters.length
                }
                character in 'a'..'z' -> letters.append(character)
                // Le macron combinant : `n̄` n'a pas de forme précomposée, et reste en deux points
                // de code après normalisation.
                character == '\u0304' && letters.endsWith("n") ->
                    marks += Mark(1, letters.length - 1)
                // Espaces, apostrophes, tirets : de la mise en forme, mais une mise en forme qui
                // dit où une syllabe s'arrête, et c'est ce que le modèle a de plus sûr.
                else -> if (letters.isNotEmpty()) breaks += letters.length
            }
        }
        return Canonical(letters.toString(), marks, breaks)
    }
}
