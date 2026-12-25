package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.pow

/** Le moteur FSRS-6, éprouvé contre les formules de référence (py-fsrs, fsrs-rs). */
class FsrsSchedulerTest {

    private val fsrs = FsrsScheduler()
    private val w = FsrsScheduler.DEFAULT_PARAMETERS
    private val zone = ZoneOffset.UTC
    private val factor = 0.9.pow(1.0 / -w[20]) - 1.0

    private fun retrievability(elapsed: Double, stability: Double) = (1 + factor * elapsed / stability).pow(-w[20])

    /**
     * La séance sert dès le matin ce qui est dû avant le soir : une carte apprise hier à 20 h et
     * réussie ce matin à 8 h a été revue le lendemain, pas deux fois le même jour.
     */
    @Test
    fun `a review the next morning is not a same-day review`() {
        val evening = Instant.parse("2027-02-28T20:00:00Z")
        val learnt = fsrs.review(LearningState("char-1", Skill.WRITING), Rating.HARD, evening, zone = zone)

        val morning = fsrs.review(learnt, Rating.GOOD, Instant.parse("2027-03-01T08:00:00Z"), zone = zone)

        // Revue en avance, elle gagne un peu moins qu'à l'heure — c'est FSRS —, mais bien plus
        // que ce qu'accorde le court terme, qui la laissait à 1,34 jour.
        assertTrue("matin=${morning.stabilityDays}", morning.stabilityDays > 2 * learnt.stabilityDays)
    }

    /** Après un oubli, des réussites quotidiennes un peu plus matinales chaque jour finissent par espacer la carte. */
    @Test
    fun `daily successes after a lapse grow the interval even when started earlier each day`() {
        var at = Instant.parse("2027-03-01T08:00:00Z")
        var state = fsrs.review(LearningState("char-1", Skill.WRITING), Rating.AGAIN, at, zone = zone)
        repeat(10) {
            at = at.plus(1, ChronoUnit.DAYS).minus(10, ChronoUnit.MINUTES)
            state = fsrs.review(state, Rating.GOOD, at, zone = zone)
        }
        assertTrue(state.stabilityDays > LearningState.VALIDATED_STABILITY_DAYS)
    }

    @Test
    fun `the new stability uses the difficulty from before the answer`() {
        val at = Instant.parse("2027-03-11T08:00:00Z")
        val state = LearningState(
            "char-1", Skill.WRITING, stabilityDays = 10.0, difficulty = 5.0,
            lastReviewAt = at.minus(10, ChronoUnit.DAYS)
        )

        val reviewed = fsrs.review(state, Rating.HARD, at, zone = zone)

        val expected = 10.0 * (1 + exp(w[8]) * (11 - 5.0) * 10.0.pow(-w[9]) *
            (exp((1 - retrievability(10.0, 10.0)) * w[10]) - 1) * w[15])
        assertEquals(expected, reviewed.stabilityDays, 1e-6)
    }

    @Test
    fun `a hard answer the same day can lower the stability`() {
        val at = Instant.parse("2027-03-01T10:00:00Z")
        val state = LearningState(
            "char-1", Skill.WRITING, stabilityDays = 5.0, difficulty = 5.0,
            lastReviewAt = at.minus(2, ChronoUnit.HOURS)
        )

        val reviewed = fsrs.review(state, Rating.HARD, at, zone = zone)

        assertEquals(5.0 * exp(w[17] * (2 - 3 + w[18])) * 5.0.pow(-w[19]), reviewed.stabilityDays, 1e-6)
        assertTrue(reviewed.stabilityDays < 5.0)
    }

    /**
     * La journée d'étude finit à 4 h (voir [StudyDay]) : une carte revue à 23 h puis à 0 h 30 l'a
     * été deux fois le même soir, et la seconde réponse suit le court terme.
     */
    @Test
    fun `a review after midnight belongs to the evening before`() {
        val state = LearningState(
            "char-1", Skill.WRITING, stabilityDays = 5.0, difficulty = 5.0,
            lastReviewAt = Instant.parse("2027-03-01T23:00:00Z")
        )

        val reviewed = fsrs.review(state, Rating.HARD, Instant.parse("2027-03-02T00:30:00Z"), zone = zone)

        assertEquals(5.0 * exp(w[17] * (2 - 3 + w[18])) * 5.0.pow(-w[19]), reviewed.stabilityDays, 1e-6)
    }
}
