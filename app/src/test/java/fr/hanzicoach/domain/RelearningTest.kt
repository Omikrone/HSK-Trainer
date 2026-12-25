package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le ré-enseignement : ce qui rechute encore reprend depuis le début.
 *
 * Un caractère oublié pour la quatrième fois n'apprend plus rien d'un test de plus. Ce qui
 * manquait, c'est le temps d'enseignement que seule la découverte offrait. Le plafond est ce qui
 * rend la chose tenable : ces cartes se paient au prix d'une découverte.
 */
class RelearningTest : PlannerFixture() {

    /**
     * Le prix d'une découverte d'un caractère de six traits. Écrit en clair plutôt que lu dans la
     * table des coûts : c'est justement l'accord entre les deux que ces tests vérifient.
     */
    private val teachingCost = 38

    @Test
    fun `what keeps lapsing is taught again instead of retested`() {
        val plan = planner.plan(
            input(states = listOf(resistingState(1)), teachingSizes = mapOf("char-1" to 6))
        )
        val card = plan.cards.single { it.itemId == "char-1" }
        assertEquals(Phase.RELEARNING, card.phase)
        assertEquals(teachingCost, card.estimatedSeconds)
    }

    /** Ré-enseigné une fois, plus révisé : la même carte deux fois serait le même exercice. */
    @Test
    fun `a re-taught item is not also queued as a review`() {
        val plan = planner.plan(
            input(states = listOf(resistingState(1)), teachingSizes = mapOf("char-1" to 6))
        )
        assertEquals(1, plan.cards.count { it.itemId == "char-1" })
        assertEquals(0, plan.countIn(Phase.REVIEW))
    }

    /**
     * Les rechutes seules ne suffisent pas : un caractère qui a beaucoup souffert mais qui tient
     * de nouveau n'a rien à réapprendre, et le lui remontrer serait une punition rétroactive.
     */
    @Test
    fun `an item that lapsed a lot but holds again stays an ordinary review`() {
        val plan = planner.plan(
            input(
                states = listOf(resistingState(1, lapses = 9, stability = 6.0)),
                teachingSizes = mapOf("char-1" to 6)
            )
        )
        assertEquals(Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /**
     * Reconnaître un sens parmi quatre n'a pas de temps d'enseignement à rejouer : son
     * « ré-enseignement » serait mot pour mot la révision qu'on cherche à ne pas reposer.
     */
    @Test
    fun `skills with nothing to show are never re-taught`() {
        for (skill in listOf(Skill.RECOGNITION, Skill.TONE)) {
            val plan = planner.plan(
                input(
                    states = listOf(resistingState(1, skill = skill, lapses = 9)),
                    teachingSizes = mapOf("char-1" to 6)
                )
            )
            assertEquals(skill.name, Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
        }
    }

    /** Les mots se ré-enseignent aussi : leur carte a le même premier temps. */
    @Test
    fun `words that keep lapsing are taught again too`() {
        val plan = planner.plan(
            input(
                states = listOf(resistingState(1, skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD)),
                teachingSizes = mapOf("vocab-1" to 2)
            )
        )
        assertEquals(Phase.RELEARNING, plan.cards.single { it.itemId == "vocab-1" }.phase)
    }

    /**
     * Une reprise réussie rend le caractère aux révisions : c'est le bug qui faisait revenir 新 en
     * « on reprend depuis le début » à chaque séance.
     *
     * La stabilité ne peut pas dire seule que la reprise a eu lieu. Un objet qui a rechuté quatre
     * fois porte une difficulté proche du maximum, et une reprise parfaitement réussie ne la
     * ramène qu'aux trois quarts d'une journée — donc toujours sous le seuil de validation. Le
     * planificateur le retrouvait « en rechute » le lendemain, et le ré-enseignait indéfiniment.
     */
    @Test
    fun `an item re-taught successfully goes back to ordinary reviews`() {
        val reTaught = resistingState(1)
        val plan = planner.plan(
            input(
                states = listOf(reTaught),
                teachingSizes = mapOf("char-1" to 6),
                lastMissed = emptySet()
            )
        )
        // Toujours fragile — ce n'est pas la question : il vient d'être repris, et une reprise
        // de plus n'apprendrait rien à qui vient de réussir.
        assertTrue(reTaught.resists)
        assertEquals(Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /** Raté de nouveau, il repasse par l'enseignement : c'est là que la reprise sert. */
    @Test
    fun `an item missed again is taught again`() {
        val plan = planner.plan(
            input(
                states = listOf(resistingState(1)),
                teachingSizes = mapOf("char-1" to 6),
                lastMissed = setOf("char-1" to Skill.WRITING)
            )
        )
        assertEquals(Phase.RELEARNING, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /**
     * Quarante objets en rechute rempliraient la séance entière de reprises, au prix d'une
     * découverte chacune, sans qu'on révise une seule fois ce qui tient encore.
     */
    @Test
    fun `re-teaching is capped so that reviews still happen`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { resistingState(it) },
                teachingSizes = (1..40).associate { "char-$it" to 6 }
            )
        )
        assertEquals(3, plan.countIn(Phase.RELEARNING))
        assertTrue(plan.countIn(Phase.REVIEW) > 0)
    }

    /** Ce qui a déjà été repris aujourd'hui compte dans le plafond du jour. */
    @Test
    fun `re-teachings already done today count against the cap`() {
        val plan = planner.plan(
            input(
                states = (1..40).map { resistingState(it) },
                teachingSizes = (1..40).associate { "char-$it" to 6 },
                playedToday = listOf(
                    played("char-1", phase = Phase.RELEARNING),
                    played("char-2", phase = Phase.RELEARNING)
                )
            )
        )
        assertEquals(1, plan.countIn(Phase.RELEARNING))
    }

    /**
     * Un objet dont on ne connaît pas la taille reste une révision ordinaire. Le tarifer au
     * hasard ferait déborder la séance, et un ré-enseignement de plus ne vaut pas une journée
     * fausse.
     */
    @Test
    fun `an item with no known size falls back to a plain review`() {
        val plan = planner.plan(input(states = listOf(resistingState(1))))
        assertEquals(Phase.REVIEW, plan.cards.single { it.itemId == "char-1" }.phase)
    }

    /** Un ré-enseignement n'est pas une nouveauté : il ne consomme pas le quota du jour. */
    @Test
    fun `re-teaching does not eat the daily quota of new characters`() {
        val plan = planner.plan(
            input(
                states = (1..3).map { resistingState(it) },
                teachingSizes = (1..3).associate { "char-$it" to 6 },
                neverSeen = (10..50).map { ref(it) }
            )
        )
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
        assertEquals(3, plan.countIn(Phase.RELEARNING))
    }

    /**
     * Le journal ne garde pas le prix d'une carte, seulement de quoi le recalculer. Un
     * ré-enseignement tarifé comme une révision rallongeait la séance à chaque interruption.
     */
    @Test
    fun `a re-teaching already played is priced as a discovery`() {
        assertEquals(
            teachingCost,
            planner.secondsSpentToday(listOf(played("char-1", phase = Phase.RELEARNING, size = 6)))
        )
    }

    /**
     * Reprendre depuis le début est une leçon, comme la découverte : elle prend les places que
     * les vagues donnent aux leçons, après les nouveaux caractères du jour (voir [SessionWaves]).
     */
    @Test
    fun `re-teaching follows the new characters`() {
        val plan = planner.plan(
            input(
                states = (1..3).map { resistingState(it) } + (10..20).map { dueState(it) },
                teachingSizes = (1..3).associate { "char-$it" to 6 },
                neverSeen = (30..50).map { ref(it) }
            )
        )
        assertEquals(Phase.DISCOVERY, plan.cards.first().phase)
        assertEquals(
            List(plan.countIn(Phase.DISCOVERY)) { Phase.DISCOVERY } + List(3) { Phase.RELEARNING },
            plan.cards.filter { it.phase.teaches }.map { it.phase }
        )
    }
}
