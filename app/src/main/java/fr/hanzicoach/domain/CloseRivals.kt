package fr.hanzicoach.domain

import java.text.Normalizer
import kotlin.math.abs
import kotlin.random.Random

/**
 * Les leurres d'une carte à choix, pris parmi les voisins les plus proches de la réponse.
 *
 * Un leurre tiré au hasard se reconnaît d'un coup d'œil : 三 ne se confond pas avec 天, et le bon
 * choix se trouve sans qu'il faille se souvenir de rien. Un leurre utile ressemble à la réponse :
 * il en partage une partie, comme 大 et 太 pour 天, ou 青 pour 情 et 晴, ou il se lit comme elle,
 * comme 她 et 它 pour 他.
 *
 * La proximité se compte ainsi :
 * - 2 points par partie commune, le caractère lui-même compris : 人 est une partie de 认 ;
 * - un trait isolé (一, 丶, 丿…) n'est pas une partie qui compte, presque tout en contient — sauf
 *   s'il est l'un des deux caractères : 一 et 三 se ressemblent vraiment ;
 * - 3 points pour la même lecture au même ton, 2 pour les mêmes lettres à un autre ton.
 *
 * Les leurres se tirent au sort parmi les deux fois plus proches qu'il n'en faut : toujours les
 * mêmes, ils finiraient par être retenus avec la réponse, et la carte se répondrait sans lire.
 *
 * Deux limites :
 * - seuls les candidats donnés sont classés : 入, d'un autre niveau que 人, ne lui est pas opposé ;
 * - deux caractères qui se ressemblent sans partie commune, comme 八 et 人, ne sont pas reconnus.
 */
object CloseRivals {

    /** Les traits qui, seuls, figurent dans presque tous les caractères. */
    private val STROKES = setOf("一", "丨", "丶", "丿", "乙", "亅", "乚", "乛")

    /** Les signes qui disent comment les parties s'assemblent (⿰, ⿱…), pas des parties. */
    private val LAYOUT = 0x2FF0..0x2FFF

    /** Une partie que la décomposition ne sait pas nommer. */
    private val UNKNOWN = setOf('？'.code, '?'.code)

    /**
     * Un caractère tel que la proximité le voit.
     *
     * @param decomposition sa décomposition en description idéographique, comme `⿰亻也` pour 他.
     * @param strokeCount départage les candidats aussi proches : à proximité égale, le plus proche
     *   en nombre de traits a la forme la plus voisine.
     */
    data class Shape(
        val glyph: String,
        val pinyin: String,
        val radical: String? = null,
        val decomposition: String? = null,
        val strokeCount: Int = 0
    )

    /** Un mot tel que la proximité le voit : ses caractères et sa lecture. */
    data class Word(val hanzi: String, val pinyin: String)

    /**
     * Jusqu'à [count] leurres pour le caractère [answer], tous différents, pris parmi [candidates].
     * Faute de candidats proches, les autres complètent, dans l'ordre où ils sont donnés.
     *
     * @param shape ce que la proximité voit de chaque candidat.
     */
    fun <T> characters(
        answer: Shape,
        candidates: List<T>,
        count: Int,
        random: Random = Random.Default,
        shape: (T) -> Shape
    ): List<T> = pick(
        candidates.map { candidate ->
            val rival = shape(candidate)
            Ranked(candidate, closeness(answer, rival), abs(rival.strokeCount - answer.strokeCount))
        },
        count,
        random
    )

    /** Comme [characters], pour un mot : les parties d'un mot sont ses caractères. */
    fun <T> words(
        answer: Word,
        candidates: List<T>,
        count: Int,
        random: Random = Random.Default,
        word: (T) -> Word
    ): List<T> = pick(candidates.map { Ranked(it, closeness(answer, word(it)), 0) }, count, random)

    /** La proximité de deux caractères, la même dans les deux sens : 0 quand rien ne les lie. */
    fun closeness(answer: Shape, rival: Shape): Int =
        2 * significant(answer, rival).intersect(significant(rival, answer)).size +
            homophony(answer.pinyin, rival.pinyin)

    /** La proximité de deux mots : leurs caractères communs, et leur lecture. */
    fun closeness(answer: Word, rival: Word): Int =
        2 * ideographs(answer.hanzi).intersect(ideographs(rival.hanzi)).size +
            homophony(answer.pinyin, rival.pinyin)

    /** Un candidat, sa proximité et, pour départager, son écart en nombre de traits. */
    private class Ranked<T>(val item: T, val score: Int, val gap: Int)

    /**
     * [count] leurres tirés parmi les deux fois plus proches : la plus grande proximité d'abord,
     * puis, à proximité égale, le nombre de traits le plus voisin.
     */
    private fun <T> pick(ranked: List<Ranked<T>>, count: Int, random: Random): List<T> {
        if (count <= 0) return emptyList()
        return ranked
            .sortedWith(compareByDescending<Ranked<T>> { it.score }.thenBy { it.gap })
            .take(count * 2)
            .shuffled(random)
            .take(count)
            .map { it.item }
    }

    /**
     * Les parties de [shape] qui comptent face à [other] : un trait isolé n'y reste que s'il est
     * l'un des deux caractères.
     */
    private fun significant(shape: Shape, other: Shape): Set<String> =
        parts(shape).filterTo(mutableSetOf()) { it !in STROKES || it == shape.glyph || it == other.glyph }

    /**
     * Le caractère, sa clé et les parties de sa décomposition, sans descendre plus bas : 天 a 大
     * pour partie, pas 人, qui est dans 大.
     *
     * Une partie peut sortir du plan multilingue de base (⺼, ou un caractère rare) : elle se lit
     * par point de code, pas par `Char`.
     */
    private fun parts(shape: Shape): Set<String> {
        val parts = mutableSetOf(shape.glyph)
        shape.radical?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
        val layout = shape.decomposition.orEmpty()
        var index = 0
        while (index < layout.length) {
            val point = layout.codePointAt(index)
            val next = index + Character.charCount(point)
            if (point !in LAYOUT && point !in UNKNOWN && !Character.isWhitespace(point)) {
                parts += layout.substring(index, next)
            }
            index = next
        }
        return parts
    }

    /** Les caractères chinois d'un texte, par point de code. */
    private fun ideographs(text: String): Set<Int> {
        val points = mutableSetOf<Int>()
        var index = 0
        while (index < text.length) {
            val point = text.codePointAt(index)
            if (Character.isIdeographic(point)) points += point
            index += Character.charCount(point)
        }
        return points
    }

    /** Une lecture réduite à ses lettres, avec ses tons, puis sans. */
    private class Reading(val toned: String, val bare: String)

    /**
     * Les lectures admises, séparées par « / » comme dans `shéi/shuí`. Le catalogue écrit les tons
     * des caractères en chiffres (`nu:3`) et ceux des mots en accents, parfois avec une majuscule
     * (`Zhōngguó`) : tout est ramené aux accents, en minuscules, sans espace ni apostrophe.
     */
    private fun readings(pinyin: String): List<Reading> = pinyin.split('/').mapNotNull { part ->
        val composed = Normalizer.normalize(part.trim(), Normalizer.Form.NFC).lowercase()
        val toned = PinyinFormatter.display(composed).filter(Char::isLetter)
        val bare = PinyinFormatter.stripTones(toned).filter(Char::isLetter)
        if (bare.isEmpty()) null else Reading(toned, bare)
    }

    /** 3 pour une même lecture au même ton, 2 pour les mêmes lettres à un autre ton, sinon 0. */
    private fun homophony(first: String, second: String): Int {
        val others = readings(second)
        return readings(first).maxOfOrNull { mine ->
            others.maxOfOrNull { other ->
                when {
                    mine.toned == other.toned -> 3
                    mine.bare == other.bare -> 2
                    else -> 0
                }
            } ?: 0
        } ?: 0
    }
}
