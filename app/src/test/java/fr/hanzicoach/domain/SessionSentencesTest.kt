package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.temporal.ChronoUnit

/**
 * Les phrases à trou : un troisième quota, et une place à part.
 *
 * Elles se répondent au clavier chinois quand tout le reste se trace au doigt, et Android ne
 * permet pas de changer d'IME par programme : elles sont donc groupées en fin de séance, pour
 * n'imposer qu'un seul changement de clavier, à un moment prévisible. Seule la carte facile qui
 * clôt la séance vient après elles.
 */
class SessionSentencesTest : PlannerFixture() {

    @Test
    fun `sentences draw on a third quota of their own`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 2, newWordsPerDay = 2, newSentencesPerDay = 2,
                budgetSeconds = 45 * 60
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertEquals(2, discovery.count { it.itemType == ItemType.CHARACTER })
        assertEquals(2, discovery.count { it.itemType == ItemType.WORD })
        assertEquals(2, discovery.count { it.itemType == ItemType.SENTENCE })
    }

    @Test
    fun `every cloze card lands after everything that is handwritten`() {
        // Android ne permet pas de changer d'IME par programme : un seul basculement de clavier
        // par séance, à un moment prévisible. Seule la carte facile qui clôt la séance vient
        // après le bloc : la vérification de char-1, une reconnaissance, qui se répond d'un geste.
        val plan = planner.plan(
            input(
                states = (1..5).map { dueState(it) } + (1..5).map { dueSentenceState(it) },
                neverSeen = (1..10).map { ref(it) },
                neverSeenSentences = (1..10).map { sentence(it) },
                claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS))),
                newCharsPerDay = 2, newSentencesPerDay = 2, budgetSeconds = 45 * 60
            )
        )
        val ending = plan.cards.last()
        assertEquals(Phase.VERIFICATION, ending.phase)
        assertTrue("la séance finit sur une carte facile", SessionWaves.Kind.of(ending).light)
        val kinds = plan.cards.dropLast(1).map { it.skill == Skill.CLOZE }
        assertTrue("il y a des cartes des deux sortes", kinds.contains(true) && kinds.contains(false))
        assertEquals(
            "les cartes au clavier doivent former un seul bloc, juste avant la fin",
            kinds.sortedBy { it }, kinds
        )
    }

    @Test
    fun `a backlog of sentences does not suspend new characters`() {
        val plan = planner.plan(
            input(
                states = (1..70).map { dueSentenceState(it) },
                neverSeen = (1..50).map { ref(it) },
                newCharsPerDay = 5
            )
        )
        assertEquals(5, plan.cards.count { it.phase == Phase.DISCOVERY && it.itemType == ItemType.CHARACTER })
    }

    @Test
    fun `sentences introduced today do not count twice`() {
        val plan = planner.plan(
            input(
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 0, newSentencesPerDay = 4, introducedSentencesToday = 3
            )
        )
        assertEquals(1, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `sentences above the target level are never introduced`() {
        val plan = planner.plan(
            input(
                neverSeenSentences = (1..50).map { sentence(it, level = 6) },
                newCharsPerDay = 0, newSentencesPerDay = 5, targetLevel = 2
            )
        )
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `free review replays a sentence as a cloze`() {
        val plan = planner.freeReview(input(states = listOf(dueSentenceState(1))))
        assertEquals(Skill.CLOZE, plan.cards.single().skill)
    }

    @Test
    fun `the session still fits its budget when words are mixed in`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { dueState(it) } + (1..40).map { dueWordState(it) },
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                newCharsPerDay = 5, newWordsPerDay = 5
            )
        )
        assertTrue("${plan.estimatedSeconds}s pour un budget de ${budget}s", plan.estimatedSeconds <= budget)
    }

    /**
     * Le prix d'une découverte d'un caractère de six traits. Écrit en clair plutôt que lu dans la
     * table des coûts : c'est justement l'accord entre les deux que ces tests vérifient.
     */
    private val teachingCost = 38

    @Test
    fun `a sentence backlog takes no more than its share of the session`() {
        val plan = planner.plan(
            input(
                states = (1..60).map { dueSentenceState(it) } + (1..60).map { dueState(it) },
                newCharsPerDay = 0
            )
        )
        val sentenceSeconds = plan.cards.filter { it.itemType == ItemType.SENTENCE }.sumOf { it.estimatedSeconds }
        assertTrue(sentenceSeconds > 0)
        assertTrue(sentenceSeconds <= budget * DailySessionPlanner.SENTENCE_SHARE)
        // Le budget libéré revient aux caractères.
        assertTrue(plan.cards.count { it.itemType == ItemType.CHARACTER } > 20)
    }

    @Test
    fun `new sentences cannot crowd out new characters and words`() {
        val plan = planner.plan(
            input(
                neverSeen = (1..50).map { ref(it) },
                neverSeenWords = (1..50).map { word(it) },
                neverSeenSentences = (1..50).map { sentence(it) },
                newCharsPerDay = 1, newWordsPerDay = 1, newSentencesPerDay = 12
            )
        )
        val discovery = plan.cards.filter { it.phase == Phase.DISCOVERY }
        assertEquals(1, discovery.count { it.itemType == ItemType.CHARACTER })
        assertEquals(1, discovery.count { it.itemType == ItemType.WORD })
        assertTrue(
            discovery.filter { it.itemType == ItemType.SENTENCE }.sumOf { it.estimatedSeconds } <=
                budget * DailySessionPlanner.SENTENCE_SHARE
        )
    }

    @Test
    fun `the sentence share survives a resumed session`() {
        val states = (1..60).map { dueSentenceState(it) } + (1..60).map { dueState(it) }
        val morning = planner.plan(input(states = states, newCharsPerDay = 0))
        val firstSentence = morning.cards.first { it.itemType == ItemType.SENTENCE }
        val resumed = planner.plan(
            input(
                states = states, newCharsPerDay = 0,
                playedToday = listOf(played(firstSentence.itemId, Skill.CLOZE, itemType = ItemType.SENTENCE))
            )
        )
        assertEquals(morning.cards.filterNot { it.itemId == firstSentence.itemId }.map { it.itemId }
            .filter { id -> morning.cards.first { it.itemId == id }.itemType == ItemType.SENTENCE },
            resumed.cards.filter { it.itemType == ItemType.SENTENCE }.map { it.itemId })
    }
}
