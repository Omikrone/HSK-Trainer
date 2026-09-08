package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.temporal.ChronoUnit

/**
 * La révision libre : la porte qui ne se ferme pas.
 *
 * Elle rejoue ce qui est déjà connu, toutes compétences, les plus fragiles d'abord, sans écrire
 * un seul état FSRS. Ses quatre règles tiennent ensemble : sans le tri par tours, quitter et
 * revenir reposait exactement les mêmes cartes ; sans le budget entier, elle n'était plus ce
 * qu'on vient y chercher une fois la séance du jour épuisée.
 */
class FreeReviewTest : PlannerFixture() {

    @Test
    fun `free review only replays characters already met`() {
        // Le catalogue déborde de nouveautés : la révision libre n'en prend aucune.
        val plan = planner.freeReview(
            input(states = (1..5).map { dueState(it) }, neverSeen = (100..150).map { ref(it) })
        )
        assertTrue(plan.cards.all { it.phase == Phase.PRACTICE })
        assertEquals((1..5).map { "char-$it" }.toSet(), plan.cards.map { it.itemId }.toSet())
    }

    @Test
    fun `free review works every skill, not just handwriting`() {
        // La prononciation et la reconnaissance sont des exercices à part entière : les réserver
        // à la séance du jour laissait la révision libre incapable de travailler ce qui ne se
        // trace pas.
        val states = listOf(Skill.WRITING, Skill.RECOGNITION, Skill.TONE).map { dueState(1, skill = it) }
        val plan = planner.freeReview(input(states = states))
        assertEquals(3, plan.cards.size)
        assertEquals(states.map { it.skill }.toSet(), plan.cards.map { it.skill }.toSet())
    }

    @Test
    fun `free review ends on the cloze cards like the daily session does`() {
        // Un seul basculement de clavier, ici comme dans la séance du jour.
        val plan = planner.freeReview(
            input(states = listOf(dueSentenceState(1), dueState(2), dueWordState(3), dueSentenceState(4)))
        )
        val cloze = plan.cards.map { it.skill == Skill.CLOZE }
        assertEquals(listOf(false, false, true, true), cloze)
    }

    @Test
    fun `free review starts with the characters that resist`() {
        val easy = dueState(1).copy(difficulty = 2.0, stabilityDays = 40.0)
        val hard = dueState(2).copy(difficulty = 9.0, lapses = 4)
        val plan = planner.freeReview(input(states = listOf(easy, hard)))
        assertEquals("char-2", plan.cards.first().itemId)
    }

    @Test
    fun `free review stays inside the session budget`() {
        val plan = planner.freeReview(input(states = (1..500).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds <= budget)
        assertTrue(plan.cards.isNotEmpty())
    }

    /**
     * Quitter la révision libre et y revenir donne la suite, pas le même début. Rien d'autre ne
     * pouvait le dire : elle n'écrit aucun état FSRS, donc ni l'échéance ni la fragilité ne
     * changent, et la séance recomposée était mot pour mot la précédente.
     */
    @Test
    fun `free review resumes where it was left`() {
        val states = (1..5).map { dueState(it) }
        val done = states.take(2).associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        // Ce qui n'a pas encore été rejoué aujourd'hui passe devant, quoi qu'en dise la fragilité.
        assertEquals(listOf("char-3", "char-4", "char-5"), plan.cards.take(3).map { it.itemId })
    }

    /**
     * Une carte rejouée ne l'est qu'une fois par tour, mais un tour épuisé en ouvre un autre : la
     * révision libre est ce qui permet de travailler une heure de plus, elle ne peut pas se fermer.
     */
    @Test
    fun `free review opens a new round once everything has been replayed`() {
        val states = (1..5).map { dueState(it) }
        val done = states.associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        assertEquals(5, plan.cards.size)
        assertEquals("char-1", plan.cards.first().itemId)
    }

    /**
     * Le tour en cours ne fait pas barrage : ce qu'il ne remplit pas revient au tour suivant. Sans
     * cela, un objet que le catalogue ne sait pas afficher — donc jamais enregistré, donc éternel
     * premier du tour — laisserait une séance d'une seule carte, sautée, et une révision libre
     * définitivement vide.
     */
    @Test
    fun `an unplayable card does not empty the free review`() {
        val states = (1..5).map { dueState(it) }
        val done = states.drop(1).associate { (it.itemId to it.skill) to 1 }
        val plan = planner.freeReview(input(states = states, practicedToday = done))
        assertEquals("char-1", plan.cards.first().itemId)
        assertEquals(5, plan.cards.size)
    }

    /** La séance du jour ne regarde pas ce que la révision libre a rejoué : ce sont deux mondes. */
    @Test
    fun `practice does not remove anything from the daily session`() {
        val states = (1..5).map { dueState(it) }
        val done = states.associate { (it.itemId to it.skill) to 3 }
        val plan = planner.plan(input(states = states, practicedToday = done))
        assertEquals(5, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `free review ignores due dates, it is not the daily session`() {
        // Rien n'est dû : la séance du jour serait vide, la révision libre non.
        val fresh = (1..5).map {
            dueState(it).copy(dueAt = now.plus(30, ChronoUnit.DAYS), stabilityDays = 60.0)
        }
        assertEquals(0, planner.plan(input(states = fresh)).countIn(Phase.REVIEW))
        assertEquals(5, planner.freeReview(input(states = fresh)).cards.size)
    }
}
