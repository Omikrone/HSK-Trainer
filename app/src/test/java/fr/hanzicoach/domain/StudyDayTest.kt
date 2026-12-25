package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** La journée d'étude va de 4 h à 4 h, à l'heure affichée par l'appareil, changements d'heure compris. */
class StudyDayTest {

    private val paris = ZoneId.of("Europe/Paris")

    private fun day(instant: String) = StudyDay.of(Instant.parse(instant), paris)

    @Test
    fun `the day turns at 4 am local time, not at midnight`() {
        // En hiver, Paris est à UTC+1.
        assertEquals(LocalDate.of(2026, 12, 24), day("2026-12-25T02:59:00Z")) // 3 h 59
        assertEquals(LocalDate.of(2026, 12, 25), day("2026-12-25T03:00:00Z")) // 4 h
        assertEquals(LocalDate.of(2026, 12, 25), day("2026-12-25T22:59:00Z")) // 23 h 59
        assertEquals(LocalDate.of(2026, 12, 25), day("2026-12-25T23:30:00Z")) // 0 h 30 le 26
    }

    @Test
    fun `a session after midnight belongs to the evening it extends`() {
        val halfPastMidnight = Instant.parse("2026-12-25T23:30:00Z")

        assertEquals(Instant.parse("2026-12-25T03:00:00Z"), StudyDay.startOf(halfPastMidnight, paris))
        assertEquals(Instant.parse("2026-12-26T03:00:00Z"), StudyDay.endOf(halfPastMidnight, paris))
    }

    /** Le 29 mars 2026, Paris passe de 2 h à 3 h : la journée d'étude du 28 ne dure que 23 heures. */
    @Test
    fun `the spring change shortens the day by one hour`() {
        assertEquals(LocalDate.of(2026, 3, 28), day("2026-03-29T01:30:00Z")) // 3 h 30, heure d'été
        assertEquals(LocalDate.of(2026, 3, 29), day("2026-03-29T02:30:00Z")) // 4 h 30, heure d'été

        val start = StudyDay.start(LocalDate.of(2026, 3, 29), paris)
        assertEquals(Instant.parse("2026-03-29T02:00:00Z"), start)
        assertEquals(Duration.ofHours(23), Duration.between(StudyDay.start(LocalDate.of(2026, 3, 28), paris), start))
    }

    /** Le 25 octobre 2026, Paris repasse de 3 h à 2 h : 2 h 30 arrive deux fois, la journée du 24 dure 25 heures. */
    @Test
    fun `the autumn change lengthens the day by one hour`() {
        assertEquals(LocalDate.of(2026, 10, 24), day("2026-10-25T00:30:00Z")) // 2 h 30, heure d'été
        assertEquals(LocalDate.of(2026, 10, 24), day("2026-10-25T01:30:00Z")) // 2 h 30, heure d'hiver

        val start = StudyDay.start(LocalDate.of(2026, 10, 25), paris)
        assertEquals(Instant.parse("2026-10-25T03:00:00Z"), start)
        assertEquals(Duration.ofHours(25), Duration.between(StudyDay.start(LocalDate.of(2026, 10, 24), paris), start))
    }
}
