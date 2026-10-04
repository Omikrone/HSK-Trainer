package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le régulateur de rythme. Ce qu'on vérifie ici n'est pas qu'il calcule juste — il ne calcule
 * presque rien — mais qu'il ne s'emballe dans aucun des cas qui l'y invitent : trop peu de
 * données, un retard soudain, une intensité changée en cours de route.
 */
class PaceControllerTest {

    private val retention = .9

    private fun signals(
        dueSeconds: Int = 0,
        budgetSeconds: Int = 15 * 60,
        reviews: Int = 0,
        successRate: Double = 1.0
    ) = PaceSignals(
        dueSeconds = dueSeconds,
        budgetSeconds = budgetSeconds,
        reviews = reviews,
        successes = Math.round(reviews * successRate).toInt()
    )

    private fun next(
        current: Int,
        signals: PaceSignals,
        intensity: Intensity = Intensity.NORMAL
    ) = PaceController.next(current, signals, intensity, retention)

    @Test
    fun `a fresh install keeps its pace rather than guessing`() {
        val decision = next(5, signals())
        assertEquals(5, decision.pace)
        assertEquals(PaceReason.WARMING_UP, decision.reason)
    }

    /**
     * Le cas qui a dicté la règle : sans échantillon minimum, trois cartes réussies le premier
     * jour suffisaient à faire monter le rythme, et trois cartes ratées à le faire tomber.
     */
    @Test
    fun `too few reviews cannot push the pace up`() {
        val decision = next(5, signals(reviews = PaceController.MIN_REVIEWS - 1, successRate = 1.0))
        assertEquals(5, decision.pace)
        assertEquals(PaceReason.WARMING_UP, decision.reason)
    }

    /**
     * Mais un retard, lui, se voit sans échantillon — et c'est précisément le cas de quelqu'un
     * qui revient après trois semaines : il n'a aucune révision récente, et cent cartes en
     * retard.
     */
    @Test
    fun `a backlog brings the pace down even without recent reviews`() {
        val decision = next(5, signals(dueSeconds = 15 * 60, reviews = 0))
        assertEquals(4, decision.pace)
        assertEquals(PaceReason.BACKLOG, decision.reason)
    }

    @Test
    fun `forgetting too much brings the pace down`() {
        val decision = next(5, signals(reviews = 40, successRate = .6))
        assertEquals(4, decision.pace)
        assertEquals(PaceReason.ERRORS, decision.reason)
    }

    @Test
    fun `room and accuracy together push the pace up`() {
        val decision = next(5, signals(dueSeconds = 60, reviews = 40, successRate = .95))
        assertEquals(6, decision.pace)
        assertEquals(PaceReason.ROOM, decision.reason)
    }

    /** Réussir sans avoir de place ne suffit pas : le retard passe avant la nouveauté. */
    @Test
    fun `accuracy alone is not enough to speed up`() {
        val decision = next(5, signals(dueSeconds = 10 * 60, reviews = 40, successRate = .95))
        assertEquals(5, decision.pace)
        assertEquals(PaceReason.HELD, decision.reason)
    }

    /**
     * Un cran par jour, dans les deux sens. Un rythme qui plonge de cinq d'un coup est aussi
     * déroutant qu'un rythme qui ne bouge jamais, et il ne remonte jamais assez vite pour qu'on
     * lui refasse confiance.
     */
    @Test
    fun `the pace never moves by more than one step`() {
        val catastrophic = signals(dueSeconds = 100 * 60, reviews = 200, successRate = .1)
        assertEquals(-1, next(10, catastrophic).moved)
        val ideal = signals(dueSeconds = 0, reviews = 200, successRate = 1.0)
        assertEquals(1, next(10, ideal).moved)
    }

    /**
     * Le plancher est à un, jamais zéro : un programme qui cesse d'introduire ne redémarre pas,
     * le retard se résorbe mais plus rien ne le remplace.
     */
    @Test
    fun `the pace never falls to zero`() {
        var pace = 4
        repeat(10) { pace = next(pace, signals(dueSeconds = 100 * 60)).pace }
        assertEquals(PaceController.MIN_PACE, pace)
    }

    @Test
    fun `each intensity has its own ceiling`() {
        val ideal = signals(dueSeconds = 0, reviews = 200, successRate = 1.0)
        for (intensity in Intensity.entries) {
            var pace = 1
            repeat(50) { pace = next(pace, ideal, intensity).pace }
            assertEquals(intensity.name, intensity.maxPace, pace)
        }
    }

    /**
     * Passer à « prudent » depuis un rythme élevé descend de plus d'un cran d'un coup. C'est la
     * seule entorse au pas unitaire, et elle est voulue : l'utilisateur vient de le demander.
     */
    @Test
    fun `lowering the intensity applies its ceiling at once`() {
        val decision = next(15, signals(reviews = 40, successRate = .95), Intensity.PRUDENT)
        assertEquals(Intensity.PRUDENT.maxPace, decision.pace)
    }

    /**
     * Les trois intensités doivent réellement différer sur les mêmes signaux, sans quoi le
     * réglage ne serait qu'un décor. Une réussite de 84 % : sous le seuil du prudent, dans les
     * clous du normal comme du soutenu — et celui-ci a de surcroît de la place pour monter.
     */
    @Test
    fun `the three intensities disagree on the same signals`() {
        val middling = signals(dueSeconds = 4 * 60, reviews = 60, successRate = .84)
        assertEquals(PaceReason.ERRORS, next(5, middling, Intensity.PRUDENT).reason)
        assertEquals(PaceReason.HELD, next(5, middling, Intensity.NORMAL).reason)
        assertEquals(PaceReason.ROOM, next(5, middling, Intensity.SOUTENU).reason)
    }

    /**
     * Les seuils suivent l'exigence de mémorisation plutôt que d'être des nombres absolus : la
     * « réussite » que mesure cette application sort de [GradeEstimator], qui n'est pas sur la
     * même échelle que le rappel qu'estime FSRS.
     */
    @Test
    fun `thresholds follow the requested retention`() {
        val observed = signals(dueSeconds = 60, reviews = 100, successRate = .79)
        assertEquals(PaceReason.ERRORS, PaceController.next(5, observed, Intensity.NORMAL, .9).reason)
        assertEquals(PaceReason.ROOM, PaceController.next(5, observed, Intensity.NORMAL, .75).reason)
    }

    /**
     * Le constat ne bouge rien. C'est ce que lisent les écrans quand ils rouvrent une journée déjà
     * résolue, et c'est le bogue qu'il ferme : changer d'intensité rejugeait la journée en cours,
     * qui pouvait alors **monter** d'un cran — une séance terminée le matin se rouvrait
     * l'après-midi sur des cartes neuves, pour être passé voir les réglages.
     */
    @Test
    fun `re-reading a resolved day never moves the pace up`() {
        val ideal = signals(dueSeconds = 0, reviews = 200, successRate = 1.0)
        val decision = PaceController.hold(5, ideal, Intensity.SOUTENU, retention)
        assertEquals(5, decision.pace)
        assertEquals(0, decision.moved)
        // Le motif, lui, reste celui du moment : c'est à cela que les écrans servent.
        assertEquals(PaceReason.ROOM, decision.reason)
    }

    /**
     * Et remettre l'intensité d'origine doit rendre le rythme d'origine. C'était le second
     * symptôme : chaque aller-retour dans les réglages ajoutait un cran de plus, sans retour.
     */
    @Test
    fun `changing the intensity and changing it back leaves the pace where it was`() {
        val ideal = signals(dueSeconds = 0, reviews = 200, successRate = 1.0)
        var pace = 5
        for (intensity in listOf(Intensity.SOUTENU, Intensity.NORMAL, Intensity.SOUTENU, Intensity.NORMAL)) {
            pace = PaceController.hold(pace, ideal, intensity, retention).pace
        }
        assertEquals(5, pace)
    }

    /**
     * Le plafond, lui, traverse la borne du jour : ce n'est pas une mesure mais une consigne, et
     * qui vient de demander « prudent » n'attend pas demain matin pour être ralenti.
     */
    @Test
    fun `the ceiling of a freshly chosen intensity applies the same day`() {
        val ideal = signals(dueSeconds = 0, reviews = 200, successRate = 1.0)
        val decision = PaceController.hold(15, ideal, Intensity.PRUDENT, retention)
        assertEquals(Intensity.PRUDENT.maxPace, decision.pace)
    }

    @Test
    fun `a session with no budget is not a division by zero`() {
        val decision = next(5, signals(dueSeconds = 500, budgetSeconds = 0))
        assertTrue(decision.load == 0f)
        assertEquals(5, decision.pace)
    }

    @Test
    fun `the backlog counts one card per item, as the session plays it`() {
        // Trois compétences échues du même caractère ne font qu'une carte dans la journée : la
        // plus anciennement échue, la prononciation en dernier.
        val due = java.time.Instant.parse("2027-03-01T08:00:00Z")
        val states = listOf(Skill.WRITING, Skill.RECOGNITION, Skill.TONE).map {
            LearningState(itemId = "char-1", skill = it, dueAt = due)
        } + LearningState(itemId = "vocab-1", skill = Skill.WORD_PRODUCTION, itemType = ItemType.WORD, dueAt = due)
        assertEquals(
            CardCost.review(Skill.WRITING) + CardCost.review(Skill.WORD_PRODUCTION),
            PaceSignals.dueSecondsOf(states.asSequence())
        )
    }

    @Test
    fun `a few hundred acquired characters no longer pin the pace to its floor`() {
        // Trente caractères échus, trois compétences chacun : compté par état, le retard
        // dépassait le plafond et le rythme tombait ; compté par carte jouée, il tient.
        val due = java.time.Instant.parse("2027-03-01T08:00:00Z")
        val states = (1..30).flatMap { index ->
            listOf(Skill.RECOGNITION, Skill.WRITING, Skill.TONE).map {
                LearningState(itemId = "char-$index", skill = it, dueAt = due)
            }
        }
        val perState = states.sumOf { CardCost.review(it.skill) }
        assertEquals(PaceReason.BACKLOG, next(5, signals(dueSeconds = perState, reviews = 100)).reason)
        val decision = next(5, signals(dueSeconds = PaceSignals.dueSecondsOf(states.asSequence()), reviews = 100))
        assertEquals(6, decision.pace)
    }
}
