package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * La file en vagues, prise seule : des cartes et leurs stabilités, sans budget ni planificateur.
 *
 * La place d'une carte ne dépend que des effectifs de chaque famille et de sa stabilité : les
 * ordres attendus se calculent donc à la main, et c'est ce que vérifient ces tests.
 */
class SessionWavesTest {

    private val stabilities = mutableMapOf<String, Double>()

    private fun card(id: String, skill: Skill, phase: Phase = Phase.REVIEW, stability: Double = 2.0): Card {
        stabilities[id] = stability
        return Card(id, ItemType.CHARACTER, skill, phase, estimatedSeconds = 10)
    }

    private fun lesson(id: String) = card(id, Skill.WRITING, Phase.DISCOVERY)
    private fun tracing(id: String, stability: Double = 2.0) = card(id, Skill.WRITING, stability = stability)
    private fun meaning(id: String, stability: Double) = card(id, Skill.RECOGNITION, stability = stability)
    private fun sound(id: String, stability: Double) = card(id, Skill.TONE, stability = stability)

    private fun order(
        pending: List<Card>,
        history: List<Card> = emptyList(),
        beforeEnd: List<Card> = emptyList()
    ): List<Card> = SessionWaves.order(history, pending, beforeEnd) { stabilities.getValue(it.itemId) }

    private fun ids(cards: List<Card>) = cards.map { it.itemId }

    @Test
    fun `the session opens on a lesson, then lessons, tracings and meanings take turns`() {
        val lessons = (1..5).map { lesson("new-$it") }
        val tracings = (1..5).map { tracing("trace-$it") }
        val meanings = (1..5).map { meaning("sens-$it", stability = it.toDouble()) }

        val queue = order(lessons + tracings + meanings)

        assertEquals(
            listOf(
                "new-1", "trace-1", "sens-1", "new-2", "trace-2", "sens-2", "new-3", "trace-3",
                "sens-3", "new-4", "trace-4", "sens-4", "new-5", "trace-5", "sens-5"
            ),
            ids(queue)
        )
    }

    @Test
    fun `meanings and sounds share the light places, and the most secure light card closes`() {
        val tracings = (1..6).map { tracing("trace-$it") }
        val meanings = listOf(meaning("sens-c", 3.0), meaning("sens-b", 2.0), meaning("sens-a", 1.0))
        val sounds = listOf(sound("ton-c", 3.5), sound("ton-b", 2.5), sound("ton-a", 1.5))

        val queue = order(sounds + tracings + meanings)

        assertEquals(
            listOf(
                "trace-1", "sens-a", "trace-2", "ton-a", "trace-3", "sens-b",
                "trace-4", "ton-b", "trace-5", "sens-c", "trace-6", "ton-c"
            ),
            ids(queue)
        )
    }

    @Test
    fun `light cards break the runs of hard ones`() {
        val tracings = (1..8).map { tracing("trace-$it") }
        val meanings = (1..4).map { meaning("sens-$it", it.toDouble()) }

        val lightness = order(tracings + meanings).map { SessionWaves.Kind.of(it).light }

        assertEquals(
            listOf(false, false, true, false, false, true, false, false, true, false, false, true),
            lightness
        )
    }

    @Test
    fun `the most fragile card comes first, and one card in three is already secure`() {
        val queue = order(
            listOf(
                tracing("fragile-4", 2.0), tracing("sure-2", 12.0), tracing("fragile-1", .5),
                tracing("fragile-3", 1.5), tracing("sure-1", 10.0), tracing("fragile-2", 1.0)
            )
        )

        assertEquals(
            listOf("fragile-1", "fragile-2", "sure-1", "fragile-3", "fragile-4", "sure-2"),
            ids(queue)
        )
    }

    @Test
    fun `the keyboard block comes just before the easy ending`() {
        val cloze = listOf(card("phrase-1", Skill.CLOZE), card("phrase-2", Skill.CLOZE))

        val queue = order(
            listOf(tracing("trace-1"), meaning("sens-1", 1.0), tracing("trace-2"), meaning("sens-2", 5.0)),
            beforeEnd = cloze
        )

        assertEquals(listOf("trace-1", "sens-1", "trace-2", "phrase-1", "phrase-2", "sens-2"), ids(queue))
    }

    /**
     * Une séance reprise rend exactement la suite de celle du matin, quel que soit le nombre de
     * cartes déjà faites — y compris quand la reprise tombe dans le bloc au clavier. Les cartes
     * jouées sont passées comme le fait le planificateur : dans l'ordre où elles ont été faites,
     * sans les phrases à trou.
     */
    @Test
    fun `a session resumed after any number of cards keeps the morning order`() {
        val day = listOf(
            lesson("new-1"), lesson("new-2"), lesson("new-3"),
            tracing("trace-1", .5), tracing("trace-2", 8.0), tracing("trace-3", 2.0),
            tracing("trace-4", 12.0), tracing("trace-5", 1.0),
            meaning("sens-1", 9.0), meaning("sens-2", 1.0), meaning("sens-3", 3.0),
            sound("ton-1", .8), sound("ton-2", 7.5)
        )
        val cloze = listOf(card("phrase-1", Skill.CLOZE))

        val morning = order(day, beforeEnd = cloze)

        assertEquals(
            listOf(
                "new-1", "trace-1", "ton-1", "new-2", "trace-5", "sens-2", "trace-2", "ton-2",
                "new-3", "trace-3", "sens-3", "trace-4", "phrase-1", "sens-1"
            ),
            ids(morning)
        )
        for (done in 0..morning.size) {
            val played = morning.take(done)
            val resumed = order(
                pending = day.filter { it !in played },
                history = played.filter { it.skill != Skill.CLOZE },
                beforeEnd = cloze.filter { it !in played }
            )
            assertEquals("reprise après $done cartes", ids(morning.drop(done)), ids(resumed))
        }
    }
}
