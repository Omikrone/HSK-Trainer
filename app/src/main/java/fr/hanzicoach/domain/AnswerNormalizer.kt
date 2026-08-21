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
}
