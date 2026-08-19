package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class DailySessionPlannerTest {

    private val now: Instant = Instant.parse("2027-03-01T08:00:00Z")
    private val budget = 15 * 60
    private val planner = DailySessionPlanner()

    private fun ref(index: Int, level: Int = 1, strokes: Int = 6) =
        CharacterRef(id = "char-$index", level = level, introOrder = index, strokeCount = strokes)

    private fun input(
        states: List<LearningState> = emptyList(),
        claims: List<ClaimedCharacter> = emptyList(),
        neverSeen: List<CharacterRef> = emptyList(),
        introducedToday: Int = 0,
        newPerDay: Int = 5,
        targetLevel: Int = 3
    ) = PlannerInput(
        now = now, budgetSeconds = budget, newPerDay = newPerDay, targetLevel = targetLevel,
        states = states, unverifiedClaims = claims, neverSeen = neverSeen,
        introducedToday = introducedToday
    )

    private fun dueState(index: Int, skill: Skill = Skill.WRITING, stability: Double = 2.0, level: Int = 1) =
        LearningState(
            charId = "char-$index", skill = skill, level = level, stabilityDays = stability,
            dueAt = now.minus(1, ChronoUnit.HOURS), lastReviewAt = now.minus(3, ChronoUnit.DAYS)
        )

    @Test
    fun `an empty slate introduces exactly the daily quota`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it) }))
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `characters already introduced today do not count twice`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it) }, introducedToday = 3))
        assertEquals(2, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `characters above the target level are never introduced`() {
        val plan = planner.plan(input(neverSeen = (1..50).map { ref(it, level = 6) }, targetLevel = 2))
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
    }

    @Test
    fun `a heavy backlog suspends new characters for the day`() {
        // Continuer à empiler du nouveau sur une dette de soixante cartes est le meilleur moyen
        // de faire abandonner : la dette prime.
        val plan = planner.plan(
            input(states = (1..80).map { dueState(it) }, neverSeen = (100..150).map { ref(it) })
        )
        assertEquals(0, plan.countIn(Phase.DISCOVERY))
        assertTrue(plan.countIn(Phase.REVIEW) > 0)
    }

    @Test
    fun `the session never exceeds its time budget`() {
        val plan = planner.plan(
            input(states = (1..200).map { dueState(it) }, neverSeen = (300..350).map { ref(it) })
        )
        assertTrue("budget dépassé : ${plan.estimatedSeconds}s", plan.estimatedSeconds <= budget)
    }

    @Test
    fun `verification cannot crowd out the new characters of the day`() {
        // Le scénario du triage massif : sans budget par phase, les déclarations noieraient
        // la découverte pendant des semaines.
        val claims = (1..600).map {
            ClaimedCharacter(ref(it), Claim.RECOGNISED, now.minus(1, ChronoUnit.DAYS))
        }
        val plan = planner.plan(input(claims = claims, neverSeen = (1000..1050).map { ref(it) }))
        assertEquals(5, plan.countIn(Phase.DISCOVERY))
        assertTrue(plan.countIn(Phase.VERIFICATION) > 0)
        assertTrue(plan.estimatedSeconds <= budget)
    }

    @Test
    fun `a character awaiting confirmation is not also reviewed the same session`() {
        // Les états amorcés par le triage sont échus dès le premier jour : sans exclusion,
        // le même caractère serait présenté en vérification puis en révision.
        val claims = listOf(ClaimedCharacter(ref(1), Claim.RECOGNISED, now.minus(1, ChronoUnit.HOURS)))
        val states = listOf(
            dueState(1, Skill.RECOGNITION),
            dueState(1, Skill.TONE),
            dueState(1, Skill.WRITING)
        )
        val plan = planner.plan(input(states = states, claims = claims))
        assertEquals(1, plan.countIn(Phase.VERIFICATION))
        assertEquals(0, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `a character already confirmed is reviewed normally`() {
        val plan = planner.plan(input(states = listOf(dueState(1, Skill.WRITING)), claims = emptyList()))
        assertEquals(1, plan.countIn(Phase.REVIEW))
    }

    @Test
    fun `claims not yet due are left alone`() {
        val claims = (1..20).map {
            ClaimedCharacter(ref(it), Claim.RECOGNISED, now.plus(5, ChronoUnit.DAYS))
        }
        assertEquals(0, planner.plan(input(claims = claims)).countIn(Phase.VERIFICATION))
    }

    @Test
    fun `discovery comes first while attention is intact`() {
        val plan = planner.plan(
            input(states = (1..10).map { dueState(it) }, neverSeen = (100..110).map { ref(it) })
        )
        val firstReview = plan.cards.indexOfFirst { it.phase == Phase.REVIEW }
        val lastDiscovery = plan.cards.indexOfLast { it.phase == Phase.DISCOVERY }
        assertTrue(lastDiscovery < firstReview)
    }

    @Test
    fun `the most fragile characters are reviewed first`() {
        val states = listOf(
            dueState(1, stability = 30.0),
            dueState(2, stability = 1.0),
            dueState(3, stability = 10.0)
        )
        val reviews = planner.plan(input(states = states)).cards.filter { it.phase == Phase.REVIEW }
        assertEquals(listOf("char-2", "char-3", "char-1"), reviews.map { it.charId })
    }

    @Test
    fun `writing costs more budget than recognition`() {
        val writing = planner.plan(input(states = (1..100).map { dueState(it, Skill.WRITING) }))
        val recognition = planner.plan(input(states = (1..100).map { dueState(it, Skill.RECOGNITION) }))
        assertTrue(
            "une carte d'écriture doit peser plus lourd qu'une reconnaissance",
            recognition.countIn(Phase.REVIEW) > writing.countIn(Phase.REVIEW)
        )
    }

    @Test
    fun `a failed card comes back at the end of the session`() {
        val plan = planner.plan(input(states = (1..5).map { dueState(it) }))
        val failed = plan.cards.first()
        val requeued = planner.requeueFailed(plan, failed)
        assertEquals(Phase.RECOVERY, requeued.cards.last().phase)
        assertEquals(failed.charId, requeued.cards.last().charId)
    }

    @Test
    fun `unused budget from one phase is spent on reviews rather than wasted`() {
        // Rien à découvrir ni à vérifier : tout le temps doit aller aux révisions.
        val plan = planner.plan(input(states = (1..100).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds > budget * 0.8)
    }

    @Test
    fun `free review only replays characters already met`() {
        // Le catalogue déborde de nouveautés : la révision libre n'en prend aucune.
        val plan = planner.freeReview(
            input(states = (1..5).map { dueState(it) }, neverSeen = (100..150).map { ref(it) })
        )
        assertTrue(plan.cards.all { it.phase == Phase.PRACTICE })
        assertEquals((1..5).map { "char-$it" }.toSet(), plan.cards.map { it.charId }.toSet())
    }

    @Test
    fun `free review proposes each character once whatever its skills`() {
        val states = Skill.entries.map { dueState(1, skill = it) } + dueState(2)
        val plan = planner.freeReview(input(states = states))
        assertEquals(2, plan.cards.size)
        assertEquals(2, plan.cards.map { it.charId }.distinct().size)
    }

    @Test
    fun `free review starts with the characters that resist`() {
        val easy = dueState(1).copy(difficulty = 2.0, stabilityDays = 40.0)
        val hard = dueState(2).copy(difficulty = 9.0, lapses = 4)
        val plan = planner.freeReview(input(states = listOf(easy, hard)))
        assertEquals("char-2", plan.cards.first().charId)
    }

    @Test
    fun `free review stays inside the session budget`() {
        val plan = planner.freeReview(input(states = (1..500).map { dueState(it) }))
        assertTrue(plan.estimatedSeconds <= budget)
        assertTrue(plan.cards.isNotEmpty())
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

/** Le scénario qui casserait l'application : un triage massif à l'installation. */
class TriageLoadTest {

    private val start: Instant = Instant.parse("2027-03-01T08:00:00Z")
    private val budget = 15 * 60
    private val planner = DailySessionPlanner()

    @Test
    fun `six hundred declared characters never blow the daily budget and all get verified`() {
        val refs = (1..600).map { CharacterRef("char-$it", level = if (it <= 246) 1 else 2, introOrder = it, strokeCount = 8) }
        val declarations = refs.map { Declaration(it, Claim.RECOGNISED) }
        val seeded = KnowledgeSeeder.seed(declarations, start, verificationsPerDay = 30)

        // Chaque déclaration amorce reconnaissance + ton, jamais l'écriture.
        assertEquals(1_200, seeded.size)
        assertFalse(seeded.any { it.skill == Skill.WRITING })

        val dueByChar = seeded.filter { it.skill == Skill.RECOGNITION }.associate { it.charId to it.dueAt }
        val verified = mutableSetOf<String>()

        for (day in 0 until 30) {
            val now = start.plus(day.toLong(), ChronoUnit.DAYS)
            val claims = refs
                .filter { it.id !in verified }
                .map { ClaimedCharacter(it, Claim.RECOGNISED, dueByChar.getValue(it.id)) }
            val plan = planner.plan(
                PlannerInput(
                    now = now, budgetSeconds = budget, newPerDay = 5, targetLevel = 2,
                    states = emptyList(), unverifiedClaims = claims,
                    neverSeen = (2000..2050).map { CharacterRef("new-$it", 1, it, 6) }
                )
            )
            assertTrue(
                "jour $day : ${plan.estimatedSeconds}s pour un budget de ${budget}s",
                plan.estimatedSeconds <= budget
            )
            plan.cards.filter { it.phase == Phase.VERIFICATION }.forEach { verified += it.charId }
        }

        assertEquals("les 600 déclarations doivent être balayées en un mois", 600, verified.size)
    }
}
