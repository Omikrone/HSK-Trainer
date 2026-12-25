package fr.hanzicoach.domain

import java.text.Normalizer
import kotlin.random.Random

/**
 * Une lecture presque juste, à opposer à la bonne quand une carte de son se répond en touchant :
 * en reprise, ou tant que l'objet est encore fragile.
 *
 * Elle ne diffère que par le ton d'une syllabe : c'est l'erreur qu'on fait vraiment, les lettres
 * étant le plus souvent retenues avant le ton. Un leurre aux lettres différentes se reconnaîtrait
 * sans qu'il faille se souvenir de rien.
 *
 * Deux limites, pour ne jamais proposer comme fausse une lecture qu'on entend :
 * - pas de 3ᵉ ton changé en 2ᵉ devant un autre 3ᵉ ton : `níhǎo` est la façon dont `nǐhǎo` se dit ;
 * - aucune lecture que [PinyinCheck] accepterait — l'autre lecture d'un caractère polyphonique,
 *   ou le ton que prend 不 ou 一 en tête de mot.
 *
 * Une syllabe neutre n'a pas de ton à changer : un mot qui n'a qu'elles, comme `le`, n'a pas de
 * leurre, et sa carte garde la saisie.
 */
object PinyinDistractor {

    private val SYLLABLE = Regex("([A-Za-züÜvV:]+)([1-5])")

    /** Les quatre tons de chaque voyelle, du 1ᵉʳ au 4ᵉ. */
    private val TONED = mapOf(
        'a' to "āáǎà", 'e' to "ēéěè", 'i' to "īíǐì", 'o' to "ōóǒò", 'u' to "ūúǔù", 'ü' to "ǖǘǚǜ",
        'A' to "ĀÁǍÀ", 'E' to "ĒÉĚÈ", 'I' to "ĪÍǏÌ", 'O' to "ŌÓǑÒ", 'U' to "ŪÚǓÙ", 'Ü' to "ǕǗǙǛ"
    )

    /** Pour chaque voyelle accentuée, la voyelle nue et le ton que l'accent note. */
    private val MARKED: Map<Char, Pair<Char, Int>> = TONED.entries
        .flatMap { (base, forms) -> forms.mapIndexed { index, form -> form to (base to index + 1) } }
        .toMap()

    /**
     * Le signe qui porte le ton d'une syllabe : la voyelle accentuée, ou le chiffre qui la suit.
     * `forms` donne ce qui s'écrit à sa place pour chacun des quatre tons.
     */
    private class Slot(val index: Int, val tone: Int, val forms: String)

    /**
     * Un leurre pour [reading], ou `null` s'il n'y en a pas.
     *
     * Seule la première des lectures séparées par « / » sert de modèle : `shéi/shuí` donne un
     * leurre de `shéi`.
     *
     * @param accepted les lectures justes, qu'un leurre ne doit jamais égaler.
     * @param hanzi l'objet interrogé, pour que [PinyinCheck] y reconnaisse un 不 ou un 一 en tête.
     */
    fun of(
        reading: String,
        accepted: List<String> = listOf(reading),
        hanzi: String = "",
        random: Random = Random.Default
    ): String? = candidatesOf(reading, accepted, hanzi).randomOrNull(random)

    /**
     * Les lectures à proposer, dans un ordre tiré au sort : la première lecture juste et jusqu'à
     * `count - 1` leurres, tous différents. Vide quand il n'y a aucun leurre — la carte garde alors
     * la saisie. Un mot court peut en avoir moins que demandé : `hǎo` n'a que trois autres tons, et
     * moins encore quand l'un d'eux est une autre lecture du caractère.
     *
     * Les autres lectures d'un caractère polyphonique ne servent pas de modèle : un leurre tiré de
     * la seconde lecture de 了 interrogerait sur une lecture qu'on n'a pas montrée.
     *
     * @param count le nombre de lectures voulu, la juste comprise : deux en reprise, quatre pour
     *   un objet encore fragile.
     */
    fun choices(
        accepted: List<String>,
        hanzi: String = "",
        count: Int = 2,
        random: Random = Random.Default
    ): List<String> {
        val first = accepted.firstOrNull()?.split('/')?.first()?.trim().orEmpty()
        val right = Normalizer.normalize(first, Normalizer.Form.NFC)
        val wrong = candidatesOf(right, accepted, hanzi).shuffled(random).take((count - 1).coerceAtLeast(0))
        if (wrong.isEmpty()) return emptyList()
        return (listOf(right) + wrong).shuffled(random)
    }

    /** Tous les leurres possibles de [reading], sans doublon ; vide s'il n'y en a aucun. */
    private fun candidatesOf(reading: String, accepted: List<String>, hanzi: String): List<String> {
        val model = Normalizer.normalize(reading.split('/').first().trim(), Normalizer.Form.NFC)
        val slots = slotsOf(model)
        val candidates = slots.flatMapIndexed { position, slot ->
            val beforeThird = slots.getOrNull(position + 1)?.tone == 3
            (1..4)
                .filter { tone -> tone != slot.tone && !(slot.tone == 3 && tone == 2 && beforeThird) }
                .map { tone -> model.take(slot.index) + slot.forms[tone - 1] + model.drop(slot.index + 1) }
        }
        return candidates.distinct()
            .filter { PinyinCheck.check(accepted, it, hanzi) != PinyinVerdict.Correct }
    }

    private fun slotsOf(reading: String): List<Slot> {
        val numbered = SYLLABLE.findAll(reading).mapNotNull { match ->
            val tone = match.groupValues[2].toInt()
            if (tone in 1..4) Slot(match.range.last, tone, "1234") else null
        }.toList()
        val marked = reading.withIndex().mapNotNull { (index, character) ->
            MARKED[character]?.let { (base, tone) -> Slot(index, tone, TONED.getValue(base)) }
        }
        return (numbered + marked).sortedBy { it.index }
    }
}
