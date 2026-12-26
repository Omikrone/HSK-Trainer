package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ProgressReportTest {

    private val zone = ZoneId.of("Europe/Paris")

    /** Un dimanche : la grille va du lundi 16 février au dimanche 15 mars. */
    private val today = LocalDate.of(2026, 3, 15)
    private val now = at(today, hour = 18)

    private fun at(day: LocalDate, hour: Int = 9, minute: Int = 0): Instant =
        day.atTime(hour, minute).atZone(zone).toInstant()

    private fun answer(day: LocalDate, millis: Long, hour: Int = 9, minute: Int = 0) =
        AnswerTime(at(day, hour, minute), millis)

    private fun tints(marks: List<StudyMark>): Map<LocalDate, Int> = marks.associate { it.date to it.tint }

    // --- Grille « 4 semaines » ---

    @Test
    fun `the grid covers four weeks from a Monday to the current week's Sunday`() {
        val marks = ProgressReport.weeks(emptyList(), goalMinutes = 15, now = now, zone = zone)

        assertEquals(28, marks.size)
        assertEquals(LocalDate.of(2026, 2, 16), ProgressReport.gridStart(now, zone))
        assertEquals(LocalDate.of(2026, 2, 16), marks.first().date)
        assertEquals(DayOfWeek.MONDAY, marks.first().date.dayOfWeek)
        assertEquals(today, marks.last().date)
        assertEquals((0L until 28L).map { marks.first().date.plusDays(it) }, marks.map { it.date })
        assertTrue(marks.none { it.future })
        assertTrue(marks.all { it.tint == 0 })
    }

    @Test
    fun `days still to come in the current week are left empty`() {
        val wednesday = LocalDate.of(2026, 3, 11)
        val marks = ProgressReport.weeks(
            listOf(answer(wednesday, 60_000)),
            goalMinutes = 15,
            now = at(wednesday, hour = 18),
            zone = zone
        )

        assertEquals(28, marks.size)
        assertEquals(LocalDate.of(2026, 2, 16), marks.first().date)
        assertEquals(LocalDate.of(2026, 3, 15), marks.last().date)
        assertEquals((12..15).map { LocalDate.of(2026, 3, it) }, marks.filter { it.future }.map { it.date })
        assertTrue(marks.filter { it.future }.all { it.tint == 0 })
        val wednesdayMark = marks.single { it.date == wednesday }
        assertFalse(wednesdayMark.future)
        assertEquals(1, wednesdayMark.tint)
    }

    @Test
    fun `a day darkens with the share of the daily goal`() {
        val answers = listOf(
            answer(LocalDate.of(2026, 3, 10), 5_000),
            // 4 min 59 : pas encore la moitié de 10 minutes.
            answer(LocalDate.of(2026, 3, 11), 120_000),
            answer(LocalDate.of(2026, 3, 11), 120_000, hour = 10),
            answer(LocalDate.of(2026, 3, 11), 59_000, hour = 11),
            // 5 minutes tout juste : la moitié.
            answer(LocalDate.of(2026, 3, 12), 100_000),
            answer(LocalDate.of(2026, 3, 12), 100_000, hour = 10),
            answer(LocalDate.of(2026, 3, 12), 100_000, hour = 11),
            // 10 minutes : l'objectif.
            answer(LocalDate.of(2026, 3, 13), 120_000),
            answer(LocalDate.of(2026, 3, 13), 120_000, hour = 10),
            answer(LocalDate.of(2026, 3, 13), 120_000, hour = 11),
            answer(LocalDate.of(2026, 3, 13), 120_000, hour = 12),
            answer(LocalDate.of(2026, 3, 13), 120_000, hour = 13)
        )

        val byDate = tints(ProgressReport.weeks(answers, goalMinutes = 10, now = now, zone = zone))

        assertEquals(0, byDate[LocalDate.of(2026, 3, 9)])
        assertEquals(1, byDate[LocalDate.of(2026, 3, 10)])
        assertEquals(1, byDate[LocalDate.of(2026, 3, 11)])
        assertEquals(2, byDate[LocalDate.of(2026, 3, 12)])
        assertEquals(ProgressReport.FULL_TINT, byDate[LocalDate.of(2026, 3, 13)])
        assertEquals(0, byDate[LocalDate.of(2026, 3, 14)])
    }

    @Test
    fun `an answer left open counts two minutes at most`() {
        val day = LocalDate.of(2026, 3, 14)
        val marks = ProgressReport.weeks(listOf(answer(day, 30 * 60_000L)), goalMinutes = 5, now = now, zone = zone)

        // Sans plafond, 30 minutes rempliraient l'objectif de 5 minutes.
        assertEquals(1, tints(marks)[day])
    }

    @Test
    fun `a goal of zero minutes counts as one minute`() {
        val marks = ProgressReport.weeks(listOf(answer(today, 60_000)), goalMinutes = 0, now = now, zone = zone)

        assertEquals(ProgressReport.FULL_TINT, tints(marks)[today])
    }

    @Test
    fun `the study day starts at four in the morning`() {
        val saturday = LocalDate.of(2026, 3, 14)
        val friday = saturday.minusDays(1)

        val night = tints(
            ProgressReport.weeks(listOf(answer(saturday, 5_000, hour = 2, minute = 30)), 15, now, zone)
        )
        assertEquals(1, night[friday])
        assertEquals(0, night[saturday])

        val morning = tints(
            ProgressReport.weeks(listOf(answer(saturday, 5_000, hour = 4, minute = 30)), 15, now, zone)
        )
        assertEquals(0, morning[friday])
        assertEquals(1, morning[saturday])
    }

    @Test
    fun `answers outside the grid are ignored`() {
        val start = ProgressReport.gridStart(now, zone)
        val answers = listOf(
            answer(start.minusDays(1), 120_000),
            answer(start.minusWeeks(2), 120_000),
            AnswerTime(now.plusSeconds(3 * 86_400L), 120_000),
            answer(start, 5_000)
        )

        val marks = ProgressReport.weeks(answers, goalMinutes = 15, now = now, zone = zone)

        assertEquals(1, marks.first().tint)
        assertTrue(marks.drop(1).all { it.tint == 0 })
    }

    // --- Prévision « 7 prochains jours » ---

    @Test
    fun `the forecast starts today and spans seven days`() {
        val days = ProgressReport.forecast(emptyList(), now, zone)

        assertEquals(ProgressReport.FORECAST_DAYS, days.size)
        assertEquals((0L until 7L).map { today.plusDays(it) }, days.map { it.date })
        assertTrue(days.all { it.count == 0 })
    }

    @Test
    fun `overdue cards count for today`() {
        val due = listOf(
            at(today.minusDays(3)),
            at(today.minusDays(1), hour = 23),
            at(today, hour = 20)
        )

        val days = ProgressReport.forecast(due, now, zone)

        assertEquals(3, days[0].count)
        assertTrue(days.drop(1).all { it.count == 0 })
    }

    @Test
    fun `cards fall on their study day and beyond the window they are left out`() {
        val due = listOf(
            // 2 h du matin : encore la journée d'aujourd'hui.
            at(today.plusDays(1), hour = 2),
            at(today.plusDays(1)),
            at(today.plusDays(1), hour = 15),
            at(today.plusDays(6)),
            at(today.plusDays(7))
        )

        val days = ProgressReport.forecast(due, now, zone)

        assertEquals(listOf(1, 2, 0, 0, 0, 0, 1), days.map { it.count })
    }

    @Test
    fun `the forecast length can be chosen`() {
        val days = ProgressReport.forecast(listOf(at(today.plusDays(2))), now, zone, days = 3)

        assertEquals(listOf(0, 0, 1), days.map { it.count })
    }
}
