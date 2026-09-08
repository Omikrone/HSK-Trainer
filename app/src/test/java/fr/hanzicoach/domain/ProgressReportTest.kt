package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Le bilan de l'onglet Progrès.
 *
 * Ce calcul vivait dans `ProgressViewModel.refresh`, d'où aucun test ne pouvait l'atteindre. Il
 * décide pourtant de six chiffres qu'on lit pour savoir où l'on en est — et deux d'entre eux, la
 * maîtrise et la difficulté, ont déjà été pris de travers : compter la maîtrise sur l'écriture
 * seule laissait « en cours » les 151 caractères du HSK 1 que le standard ne fait que lire, et
 * compter la difficulté sur les seuls oublis peignait en rouge, à vie, ce qui avait fini par
 * tenir.
 */
class ProgressReportTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 3, 15)
    private val now = today.atTime(LocalTime.of(18, 0)).atZone(zone).toInstant()

    private fun at(day: LocalDate, hour: Int = 9): Instant =
        day.atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant()

    private fun state(
        id: String,
        skill: Skill = Skill.WRITING,
        stability: Double = 0.5,
        lapses: Int = 0,
        level: Int = 1,
        itemType: ItemType = ItemType.CHARACTER,
        dueAt: Instant = now,
        difficulty: Double = 5.0
    ) = LearningState(
        itemId = id, skill = skill, itemType = itemType, level = level,
        stabilityDays = stability, difficulty = difficulty, dueAt = dueAt, lapses = lapses,
        lastReviewAt = now.minusSeconds(86_400)
    )

    private fun log(
        id: String,
        skill: Skill = Skill.WRITING,
        phase: Phase = Phase.REVIEW,
        success: Boolean = true,
        minutes: Long = 1,
        on: LocalDate = today
    ) = ReviewLog(
        itemId = id, skill = skill, phase = phase, success = success,
        durationMillis = minutes * 60_000, reviewedAt = at(on)
    )

    private fun report(
        states: List<LearningState> = emptyList(),
        journal: List<ReviewLog> = emptyList(),
        demandsWriting: Set<String> = emptySet()
    ) = ProgressReport.of(states, journal, demandsWriting, now, zone)

    // --- Maîtrise et exigence du standard ---------------------------------------------------

    @Test
    fun `a character the standard only reads is mastered on recognition alone`() {
        val report = report(
            states = listOf(state("char-1", Skill.RECOGNITION, stability = 30.0)),
            demandsWriting = emptySet()
        )
        assertEquals(1, report.mastered)
        assertEquals(0, report.learning)
    }

    @Test
    fun `the same character is only in progress once the standard demands its stroke order`() {
        val report = report(
            states = listOf(state("char-1", Skill.RECOGNITION, stability = 30.0)),
            demandsWriting = setOf("char-1")
        )
        // La reconnaissance ne satisfait pas une exigence d'écriture : le caractère n'est plus
        // compté du tout, ni maîtrisé ni en cours, puisqu'aucun état ne répond à ce qu'on demande.
        assertEquals(0, report.mastered)
        assertEquals(0, report.learning)
    }

    @Test
    fun `writing satisfies a demand for reading`() {
        val report = report(
            states = listOf(state("char-1", Skill.WRITING, stability = 30.0)),
            demandsWriting = emptySet()
        )
        assertEquals(1, report.mastered)
    }

    @Test
    fun `a character below the threshold counts as in progress, not mastered`() {
        val report = report(states = listOf(state("char-1", Skill.WRITING, stability = 20.9)))
        assertEquals(0, report.mastered)
        assertEquals(1, report.learning)
    }

    @Test
    fun `the two skills of one character never count it twice`() {
        val report = report(
            states = listOf(
                state("char-1", Skill.RECOGNITION, stability = 30.0),
                state("char-1", Skill.WRITING, stability = 30.0)
            )
        )
        assertEquals(1, report.mastered)
        assertEquals(0, report.learning)
    }

    @Test
    fun `words and sentences never enter the character counters`() {
        val report = report(
            states = listOf(
                state("vocab-1", Skill.WORD_PRODUCTION, stability = 30.0, itemType = ItemType.WORD),
                state("sent-1", Skill.CLOZE, stability = 30.0, itemType = ItemType.SENTENCE)
            )
        )
        assertEquals(0, report.mastered)
        assertEquals(0, report.learning)
        assertTrue(report.byLevel.isEmpty())
    }

    // --- Difficulté : la dernière réponse, pas le passé --------------------------------------

    @Test
    fun `an item is in trouble when it has lapsed and was just missed`() {
        val report = report(
            states = listOf(state("char-1", lapses = 3)),
            journal = listOf(log("char-1", success = false))
        )
        assertEquals(1, report.struggling)
        assertEquals(listOf("char-1"), report.resisting.map { it.itemId })
    }

    @Test
    fun `an item picked up again leaves the red`() {
        // La dernière réponse fait foi : deux oublis anciens ne condamnent plus un caractère qu'on
        // vient de retrouver.
        val report = report(
            states = listOf(state("char-1", lapses = 3)),
            journal = listOf(
                log("char-1", success = false, on = today.minusDays(3)),
                log("char-1", success = true)
            )
        )
        assertEquals(0, report.struggling)
        assertTrue(report.resisting.isEmpty())
    }

    @Test
    fun `a single lapse is learning, not trouble`() {
        val report = report(
            states = listOf(state("char-1", lapses = 1)),
            journal = listOf(log("char-1", success = false))
        )
        assertEquals(0, report.struggling)
    }

    @Test
    fun `a failed free review does not paint an item red`() {
        // S'entraîner n'est pas être interrogé : la révision libre ne décide pas de la couleur,
        // exactement comme dans la grille des caractères.
        val report = report(
            states = listOf(state("char-1", lapses = 3)),
            journal = listOf(
                log("char-1", success = true, on = today.minusDays(1)),
                log("char-1", phase = Phase.PRACTICE, success = false)
            )
        )
        assertEquals(0, report.struggling)
    }

    @Test
    fun `each skill of an item is judged on its own last answer`() {
        val report = report(
            states = listOf(
                state("char-1", Skill.WRITING, lapses = 3),
                state("char-1", Skill.TONE, lapses = 3)
            ),
            journal = listOf(
                log("char-1", Skill.WRITING, success = true),
                log("char-1", Skill.TONE, success = false)
            )
        )
        // Un seul objet en difficulté — c'est le ton qui flanche —, mais une seule ligne à montrer.
        assertEquals(1, report.struggling)
        assertEquals(listOf(Skill.TONE), report.resisting.map { it.skill })
    }

    @Test
    fun `what resists is listed most fragile first and never beyond the shown limit`() {
        val states = (1..15).map { state("char-$it", lapses = 2 + it) }
        val journal = (1..15).map { log("char-$it", success = false) }
        val report = report(states = states, journal = journal)

        assertEquals(15, report.struggling)
        assertEquals(ProgressReport.SHOWN, report.resisting.size)
        // Le plus d'oublis en tête : c'est ce qui pèse le plus lourd dans la fragilité.
        assertEquals("char-15", report.resisting.first().itemId)
        val fragilities = report.resisting.map { it.fragility(now) }
        assertEquals(fragilities.sortedDescending(), fragilities)
    }

    // --- Série ------------------------------------------------------------------------------

    @Test
    fun `the streak counts the consecutive days ending today`() {
        val report = report(
            journal = (0..4).map { log("char-1", on = today.minusDays(it.toLong())) }
        )
        assertEquals(5, report.streakDays)
    }

    @Test
    fun `a missed day breaks the streak`() {
        val report = report(
            journal = listOf(0L, 1L, 3L, 4L).map { log("char-1", on = today.minusDays(it)) }
        )
        assertEquals(2, report.streakDays)
    }

    @Test
    fun `a day without a single answer leaves no streak at all`() {
        val report = report(journal = listOf(log("char-1", on = today.minusDays(1))))
        assertEquals(0, report.streakDays)
    }

    @Test
    fun `free review keeps the streak alive`() {
        // Elle ne fait pas avancer la mémorisation, mais c'est bien du travail : la série la compte.
        val report = report(journal = listOf(log("char-1", phase = Phase.PRACTICE)))
        assertEquals(1, report.streakDays)
    }

    // --- Activité et prévision ---------------------------------------------------------------

    @Test
    fun `the activity covers a fortnight ending today`() {
        val report = report()
        assertEquals(ProgressReport.ACTIVITY_DAYS, report.activity.size)
        assertEquals(today.minusDays(13), report.activity.first().date)
        assertEquals(today, report.activity.last().date)
    }

    @Test
    fun `each day of the activity counts the answers given that day`() {
        val report = report(
            journal = listOf(
                log("char-1", on = today),
                log("char-2", on = today),
                log("char-3", phase = Phase.PRACTICE, on = today),
                log("char-4", on = today.minusDays(1)),
                // Hors fenêtre : compté nulle part, mais sans faire dérailler le reste.
                log("char-5", on = today.minusDays(40))
            )
        )
        assertEquals(3, report.activity.last().count)
        assertEquals(1, report.activity[ProgressReport.ACTIVITY_DAYS - 2].count)
        assertEquals(0, report.activity.first().count)
    }

    @Test
    fun `the forecast covers a month starting today`() {
        val report = report()
        assertEquals(ProgressReport.FORECAST_DAYS, report.forecast.size)
        assertEquals(today, report.forecast.first().date)
        assertEquals(today.plusDays(29), report.forecast.last().date)
    }

    @Test
    fun `the forecast counts what falls due each day, overdue cards included in today`() {
        val report = report(
            states = listOf(
                state("char-1", dueAt = at(today, hour = 21)),
                state("char-2", dueAt = at(today.plusDays(3))),
                state("char-3", dueAt = at(today.plusDays(3))),
                // Une échéance au-delà de l'horizon ne se compte nulle part.
                state("char-4", dueAt = at(today.plusDays(60)))
            )
        )
        assertEquals(1, report.forecast.first().count)
        assertEquals(2, report.forecast[3].count)
        assertEquals(0, report.forecast.last().count)
    }

    // --- Temps, réussite, avancement par niveau ----------------------------------------------

    @Test
    fun `study time and accuracy count every answer, free review included`() {
        val report = report(
            journal = listOf(
                log("char-1", success = true, minutes = 2),
                log("char-2", success = false, minutes = 2),
                log("char-3", phase = Phase.PRACTICE, success = true, minutes = 2)
            )
        )
        assertEquals(6, report.minutesStudied)
        assertEquals(66, report.accuracy)
    }

    @Test
    fun `an empty journal is not a division by zero`() {
        val report = report()
        assertEquals(0, report.accuracy)
        assertEquals(0, report.minutesStudied)
        assertEquals(0, report.streakDays)
        assertTrue(report.resisting.isEmpty())
    }

    @Test
    fun `the level table counts mastered characters over the characters met`() {
        val report = report(
            states = listOf(
                state("char-1", stability = 30.0, level = 1),
                state("char-2", stability = 2.0, level = 1),
                state("char-3", stability = 30.0, level = 2),
                state("vocab-1", stability = 30.0, level = 1, itemType = ItemType.WORD)
            )
        )
        assertEquals(1 to 2, report.byLevel[1])
        assertEquals(1 to 1, report.byLevel[2])
        assertFalse(3 in report.byLevel)
    }
}
