package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSplitTest {

    private fun card(seconds: Int, phase: Phase = Phase.REVIEW, id: String = "x") =
        Card(id, ItemType.CHARACTER, Skill.WRITING, phase, seconds)

    private fun plan(vararg seconds: Int) = SessionPlan(seconds.map { card(it) })

    @Test
    fun `a short session is never split`() {
        assertFalse(SessionSplit.splittable(15))
        assertFalse(SessionSplit.splittable(20))
        assertEquals(1, SessionSplit.maxBlocks(20))
        assertTrue(SessionSplit.splittable(25))
    }

    @Test
    fun `the advice cuts no finer than needed`() {
        // Chaque bloc doit passer sous le seuil, et pas davantage : deux fois quinze valent mieux
        // que trois fois dix, qui ne font qu'un rendez-vous de plus à ne pas manquer.
        assertEquals(2, SessionSplit.recommendedBlocks(30))
        assertEquals(2, SessionSplit.recommendedBlocks(40))
        assertEquals(3, SessionSplit.recommendedBlocks(45))
        assertEquals(1, SessionSplit.recommendedBlocks(20))
    }

    @Test
    fun `a block never lasts less than the floor`() {
        // Quarante-cinq minutes en neuf blocs de cinq seraient neuf rendez-vous : le plafond et le
        // plancher bornent le choix offert.
        assertEquals(SessionSplit.MAX_BLOCKS, SessionSplit.maxBlocks(45))
        assertEquals(3, SessionSplit.maxBlocks(24))
    }

    @Test
    fun `a chosen split survives a session shortened then lengthened`() {
        // Le réglage est borné à la lecture, pas écrasé : la valeur choisie reste écrite.
        assertEquals(1, SessionSplit.blocks(sessionMinutes = 15, chosen = 3))
        assertEquals(3, SessionSplit.blocks(sessionMinutes = 30, chosen = 3))
    }

    @Test
    fun `the blocks share the day, they do not add up to more`() {
        val split = SessionSplit(blocks = 3, budgetSeconds = 30 * 60)
        assertEquals(10 * 60, split.blockSeconds)
    }

    @Test
    fun `the first block takes the head of the day and leaves the rest`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        // Quatre cartes de cent secondes : la borne du premier bloc tombe à trois cents.
        val block = split.blockOf(plan(100, 100, 100, 100, 100, 100), spentSeconds = 0)

        assertEquals(0, block.index)
        assertEquals(2, block.count)
        assertEquals(3, block.plan.cards.size)
        assertEquals(300, block.laterSeconds)
    }

    @Test
    fun `the block ends after the card that crosses its boundary, never before`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        // Deux cents secondes faites : la deuxième carte du bloc court de 275 à 350 et franchit
        // donc la borne des trois cents. Elle appartient quand même au premier bloc — une carte
        // ne se coupe pas en deux.
        val block = split.blockOf(plan(75, 75, 75), spentSeconds = 200)

        assertEquals(0, block.index)
        assertEquals(2, block.plan.cards.size)
        assertEquals(75, block.laterSeconds)
    }

    @Test
    fun `resuming inside a block continues that block instead of opening another`() {
        val split = SessionSplit(blocks = 3, budgetSeconds = 900)
        // Cent secondes faites sur un bloc qui en vaut trois cents : on est toujours dans le
        // premier, et il n'en reste que deux cents à prendre.
        val block = split.blockOf(plan(100, 100, 100, 100, 100, 100, 100, 100), spentSeconds = 100)

        assertEquals(0, block.index)
        assertEquals(3, block.count)
        assertEquals(2, block.plan.cards.size)
    }

    @Test
    fun `a sliver of a block is folded into the next one`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        // Vingt secondes avant la borne : rouvrir le premier bloc pour cela ferait une cérémonie
        // de fin de bloc pour une carte.
        val block = split.blockOf(plan(100, 100, 100), spentSeconds = 280)

        assertEquals(1, block.index)
        assertEquals(3, block.plan.cards.size)
        assertEquals(0, block.laterSeconds)
    }

    @Test
    fun `a recovery met before the boundary keeps its place`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        val day = listOf(
            card(100, id = "a"), card(100, Phase.RECOVERY, id = "r"), card(100, id = "b"),
            card(100, id = "c"), card(100, id = "d"), card(100, id = "e")
        )
        // La borne tombe à trois cents secondes de travail prévu : le rattrapage ne compte pas.
        val block = split.blockOf(SessionPlan(day), spentSeconds = 0)

        assertEquals(0, block.index)
        assertEquals(day.take(4), block.plan.cards)
        assertEquals(200, block.laterSeconds)
    }

    @Test
    fun `a recovery past the boundary comes back at the end of its block`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        val r1 = card(100, Phase.RECOVERY, id = "r1")
        val r2 = card(100, Phase.RECOVERY, id = "r2")
        val a = card(100, id = "a")
        val b = card(100, id = "b")
        val c = card(100, id = "c")
        val d = card(100, id = "d")
        val e = card(100, id = "e")
        // La journée recomposée ne connaît pas les blocs : elle range ces deux rattrapages après
        // la borne. La séance, elle, les avait remis à la fin du bloc où ils ont été ratés.
        val block = split.blockOf(SessionPlan(listOf(a, b, c, d, r1, e, r2)), spentSeconds = 0)

        assertEquals(0, block.index)
        assertEquals(listOf(a, b, c, r1, r2), block.plan.cards)
        assertEquals(200, block.laterSeconds)
    }

    @Test
    fun `the last block carries everything left, overrun included`() {
        val split = SessionSplit(blocks = 2, budgetSeconds = 600)
        // Le budget est dépassé — une carte ratée est revenue en rattrapage. Elle appartient au
        // dernier bloc, et non à un troisième dont personne n'a parlé.
        val block = split.blockOf(plan(100, 100), spentSeconds = 580)

        assertEquals(1, block.index)
        assertEquals(2, block.count)
        assertEquals(2, block.plan.cards.size)
        assertEquals(0, block.laterSeconds)
    }

    @Test
    fun `a day whose work is short is not cut into blocks that would never come`() {
        val split = SessionSplit(blocks = 3, budgetSeconds = 1800)
        // Le réglage dit trois, mais la journée ne pèse que huit minutes : elle tient en un bloc.
        val block = split.blockOf(plan(120, 120, 120, 120), spentSeconds = 0)

        assertEquals(1, block.count)
        assertFalse(block.split)
        assertEquals(4, block.plan.cards.size)
    }

    @Test
    fun `an undivided day hands the whole session over untouched`() {
        val split = SessionSplit(blocks = 1, budgetSeconds = 900)
        val day = plan(100, 100, 100, 100)
        val block = split.blockOf(day, spentSeconds = 0)

        assertEquals(day.cards, block.plan.cards)
        assertEquals(1, block.count)
        assertFalse(block.hasLater)
    }

    @Test
    fun `the blocks of a day cover it once and only once`() {
        // La propriété qui compte : enchaîner les blocs rend exactement la séance du jour, dans
        // le même ordre, sans carte perdue ni jouée deux fois.
        val split = SessionSplit(blocks = 3, budgetSeconds = 900)
        val day = plan(60, 90, 45, 120, 75, 60, 90, 45, 120, 75, 60, 90)

        val seen = mutableListOf<Card>()
        var spent = 0
        var guard = 0
        while (seen.size < day.cards.size) {
            val block = split.blockOf(SessionPlan(day.cards.drop(seen.size)), spent)
            assertTrue("un bloc vide bloquerait la journée", block.plan.cards.isNotEmpty())
            seen += block.plan.cards
            spent += block.plan.estimatedSeconds
            assertTrue("boucle sans fin", guard++ < 10)
        }
        assertEquals(day.cards, seen)
    }
}
