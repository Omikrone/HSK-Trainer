package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La journée composée d'un seul geste, telle que l'accueil l'annonce et que la séance la sert.
 */
class ComposedDayTest : PlannerFixture() {

    /**
     * L'accueil et la séance lisaient la même chose de deux calculs recopiés. Leur désaccord
     * aurait été de la pire espèce : le bouton promet un bloc, la séance en ouvre un autre, et
     * aucun des deux écrans n'a l'air en tort.
     */
    @Test
    fun `the composed day agrees with the plan and the split it is made of`() {
        val states = (1..60).map { dueState(it, Skill.WRITING) }
        val input = input(states = states, neverSeen = (1..5).map { ref(it + 100) })

        val composed = planner.composeDay(input, blocks = 3)

        assertEquals(planner.plan(input).cards, composed.plan.cards)
        assertEquals(planner.secondsSpentToday(input.playedToday), composed.spentSeconds)
        assertEquals(
            SessionSplit(3, input.budgetSeconds).blockOf(composed.plan, composed.spentSeconds),
            composed.block
        )
    }

    @Test
    fun `the block served is the head of the day, never something else`() {
        val input = input(states = (1..60).map { dueState(it, Skill.WRITING) })
        val composed = planner.composeDay(input, blocks = 3)

        assertEquals(
            composed.plan.cards.take(composed.block.plan.cards.size),
            composed.block.plan.cards
        )
        assertTrue(composed.block.plan.cards.size < composed.plan.cards.size)
    }

    @Test
    fun `an undivided day hands the whole plan over as its only block`() {
        val input = input(states = (1..20).map { dueState(it, Skill.WRITING) })
        val composed = planner.composeDay(input, blocks = 1)

        assertEquals(composed.plan.cards, composed.block.plan.cards)
        assertEquals(1, composed.block.count)
    }
}
