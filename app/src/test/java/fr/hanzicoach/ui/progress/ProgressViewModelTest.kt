package fr.hanzicoach.ui.progress

import fr.hanzicoach.ui.ItemStage
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressViewModelTest {

    private fun items(level: Int, vararg stages: ItemStage) = stages.map { level to it }

    @Test
    fun `each level counts solid items and the ones being learned`() {
        val all = items(1, ItemStage.SOLID, ItemStage.SOLID, ItemStage.LEARNING, ItemStage.FRAGILE, ItemStage.NEW) +
            items(2, ItemStage.LEARNING, ItemStage.NEW, ItemStage.NEW, ItemStage.NEW)

        val bars = levelBars(all, targetLevel = 1, goalLevel = 0)

        assertEquals(listOf(1, 2), bars.map { it.level })
        assertEquals(LevelBar(level = 1, solid = 2, started = 2, total = 5), bars[0])
        assertEquals(40, bars[0].percent)
        assertEquals(0.4f, bars[0].solidRatio, 0.0001f)
        assertEquals(0.4f, bars[0].startedRatio, 0.0001f)
        assertEquals(LevelBar(level = 2, solid = 0, started = 1, total = 4), bars[1])
        assertEquals(0, bars[1].percent)
    }

    @Test
    fun `levels not started yet stay hidden beyond the target`() {
        val all = items(1, ItemStage.LEARNING) + items(3, ItemStage.NEW, ItemStage.NEW)

        val bars = levelBars(all, targetLevel = 2, goalLevel = 0)

        assertEquals(listOf(1, 2), bars.map { it.level })
    }

    @Test
    fun `the goal level is shown even when empty`() {
        val bars = levelBars(items(1, ItemStage.NEW), targetLevel = 1, goalLevel = 3)

        assertEquals(listOf(1, 2, 3), bars.map { it.level })
        assertEquals(0, bars[2].total)
        assertEquals(0, bars[2].percent)
        assertEquals(0f, bars[2].solidRatio, 0f)
        assertEquals(0f, bars[2].startedRatio, 0f)
    }

    @Test
    fun `levels stay between one and six`() {
        assertEquals(listOf(1), levelBars(emptyList(), targetLevel = 0, goalLevel = 0).map { it.level })
        assertEquals((1..6).toList(), levelBars(emptyList(), targetLevel = 1, goalLevel = 9).map { it.level })
    }
}
