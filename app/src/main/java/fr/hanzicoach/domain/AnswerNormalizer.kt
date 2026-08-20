package fr.hanzicoach.domain

import java.text.Normalizer

object AnswerNormalizer {
    /**
     * Normalise une réponse en chinois avant comparaison stricte.
     *
     * Deux écarts n'ont rien à voir avec la langue et ne doivent pas compter comme des fautes :
     * la ponctuation pleine chasse des claviers chinois (，。？！) face à sa forme demi-chasse, et
     * les espaces qu'un clavier pinyin insère parfois entre les syllabes. Tout le reste est
     * comparé caractère par caractère : en chinois, une forme voisine est un autre mot.
     */
    fun chinese(value: String): String {
        val fullWidth = "，。？！：；（）【】《》、"
        val halfWidth = ",.?!:;()[]<>,"
        return value.map { character ->
            val index = fullWidth.indexOf(character)
            if (index >= 0) halfWidth[index] else character
        }.joinToString("").filterNot { it.isWhitespace() }
    }

    fun french(value: String): String = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('’', '\'').replace(Regex("\\s+"), " ").trim()

    fun pinyin(value: String): String {
        val toneMarks = mapOf('ā' to "a1", 'á' to "a2", 'ǎ' to "a3", 'à' to "a4", 'ē' to "e1", 'é' to "e2", 'ě' to "e3", 'è' to "e4",
            'ī' to "i1", 'í' to "i2", 'ǐ' to "i3", 'ì' to "i4", 'ō' to "o1", 'ó' to "o2", 'ǒ' to "o3", 'ò' to "o4",
            'ū' to "u1", 'ú' to "u2", 'ǔ' to "u3", 'ù' to "u4", 'ǖ' to "v1", 'ǘ' to "v2", 'ǚ' to "v3", 'ǜ' to "v4", 'ü' to "v")
        return value.lowercase().replace("u:", "v").map { toneMarks[it] ?: it.toString() }.joinToString("")
            .replace(Regex("[\\s'’-]+"), " ").trim().split(' ').joinToString(" ") { syllable ->
                val tone = syllable.firstOrNull { it in '1'..'5' }
                if (tone == null || syllable.last() == tone) syllable else syllable.filterNot { it in '1'..'5' } + tone
            }
    }
}
