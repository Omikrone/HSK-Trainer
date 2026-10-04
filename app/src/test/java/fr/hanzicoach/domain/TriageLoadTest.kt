package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Le scénario qui casserait l'application : un triage massif à l'installation. */
class TriageLoadTest {

    /** Même convention que dans [DailySessionPlannerTest] : par défaut, le tracé est demandé. */
    private fun ref(index: Int, level: Int = 1, strokes: Int = 6, writeLevel: Int? = level) =
        CharacterRef(
            id = "char-$index", level = level, writeLevel = writeLevel, introOrder = index,
            strokeCount = strokes
        )


    private val start: Instant = Instant.parse("2027-03-01T08:00:00Z")
    private val budget = 15 * 60
    private val planner = DailySessionPlanner()

    /**
     * Le débit de semis est celui que la séance absorbe, et non un nombre écrit à la main : c'est
     * la seule façon d'être sûr que la file de vérification se vide. Semer trente déclarations
     * par jour dans une séance qui n'en joue que quinze laisserait un retard grandir chaque jour
     * sans que l'utilisateur puisse rien y faire.
     */
    @Test
    fun `six hundred declared characters never blow the daily budget and all get verified`() {
        val refs = (1..600).map { ref(it, level = if (it <= 246) 1 else 2, strokes = 8) }
        val declarations = refs.map { Declaration(it, Claim.RECOGNISED) }
        val rate = planner.verificationsPerSession(budget)
        val seeded = KnowledgeSeeder.seed(declarations, start, verificationsPerDay = rate)

        // Chaque déclaration amorce reconnaissance + ton, jamais l'écriture.
        assertEquals(1_200, seeded.size)
        assertFalse(seeded.any { it.skill == Skill.WRITING })

        val dueByChar = seeded.filter { it.skill == Skill.RECOGNITION }.associate { it.itemId to it.dueAt }
        val verified = mutableSetOf<String>()
        val horizon = (refs.size + rate - 1) / rate

        for (day in 0 until horizon) {
            val now = start.plus(day.toLong(), ChronoUnit.DAYS)
            val claims = refs
                .filter { it.id !in verified }
                .map { ClaimedCharacter(it, Claim.RECOGNISED, dueByChar.getValue(it.id)) }
            val plan = planner.plan(
                PlannerInput(
                    now = now, dayEnd = now.plus(1, ChronoUnit.DAYS),
                    budgetSeconds = budget, newCharsPerDay = 5, newWordsPerDay = 0,
                    newSentencesPerDay = 0, targetLevel = 2,
                    states = emptyList(), unverifiedClaims = claims,
                    neverSeen = (2000..2050).map { ref(it, level = 1) }
                )
            )
            assertTrue(
                "jour $day : ${plan.estimatedSeconds}s pour un budget de ${budget}s",
                plan.estimatedSeconds <= budget
            )
            plan.cards.filter { it.phase == Phase.VERIFICATION }.forEach { verified += it.itemId }
        }

        assertEquals("les 600 déclarations doivent toutes être balayées", 600, verified.size)
    }

    /**
     * Ce que le triage sème en un jour, la séance doit le jouer en un jour.
     *
     * Les deux nombres viennent d'endroits différents — l'un du semis, l'autre de la part de
     * budget réservée à la vérification — et rien ne les tenait accordés : c'est ainsi qu'une
     * carte facturée six secondes et jouée comme une carte d'écriture a pu faire déborder la
     * première séance du double de sa durée. Ce test les compare directement.
     */
    @Test
    fun `the seeding rate is exactly what one session verifies`() {
        for (minutes in listOf(5, 10, 15, 20, 30, 45)) {
            val budget = minutes * 60
            val rate = planner.verificationsPerSession(budget)
            val refs = (1..rate * 3).map { ref(it, strokes = 8) }
            val claims = refs.map { ClaimedCharacter(it, Claim.RECOGNISED, start) }
            val plan = planner.plan(
                PlannerInput(
                    now = start, dayEnd = start.plus(1, ChronoUnit.DAYS),
                    budgetSeconds = budget, newCharsPerDay = 0, newWordsPerDay = 0,
                    newSentencesPerDay = 0, targetLevel = 1,
                    states = emptyList(), unverifiedClaims = claims, neverSeen = emptyList()
                )
            )
            assertEquals("$minutes min", rate, plan.countIn(Phase.VERIFICATION))
        }
    }
}
