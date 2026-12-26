package fr.hanzicoach.ui

import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.domain.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le stade affiché dans le lexique, la fiche et les progrès (voir [stageOf]). */
class ItemStageTest {

    private fun row(skill: Skill, stability: Double, lapses: Int = 0, lastMissed: Boolean = false) =
        MasteryRow("char-6765", skill.name, stability, lapses, 0L, lastMissed)

    @Test
    fun `sans etat le caractere est nouveau`() {
        assertEquals(ItemStage.NEW, stageOf(emptyList(), Skill.RECOGNITION))
    }

    @Test
    fun `lu depuis trois semaines et lecture demandee est solide`() {
        assertEquals(ItemStage.SOLID, stageOf(listOf(row(Skill.RECOGNITION, 23.0)), Skill.RECOGNITION))
    }

    @Test
    fun `quand le trace est demande c est l ecriture qui tranche`() {
        val rows = listOf(row(Skill.RECOGNITION, 23.0), row(Skill.WRITING, 8.3), row(Skill.TONE, 8.4))
        assertEquals(ItemStage.LEARNING, stageOf(rows, Skill.WRITING))
    }

    @Test
    fun `l ecriture vaut lecture`() {
        val rows = listOf(row(Skill.WRITING, 30.0), row(Skill.RECOGNITION, 2.0))
        assertEquals(ItemStage.SOLID, stageOf(rows, Skill.RECOGNITION))
    }

    @Test
    fun `jamais trace quand le trace est demande reste en cours`() {
        val rows = listOf(row(Skill.RECOGNITION, 30.0), row(Skill.TONE, 25.0))
        assertEquals(ItemStage.LEARNING, stageOf(rows, Skill.WRITING))
    }

    @Test
    fun `a reprendre est fragile quelle que soit la stabilite`() {
        val rows = listOf(row(Skill.RECOGNITION, 40.0), row(Skill.TONE, 1.0, lapses = 2, lastMissed = true))
        assertTrue(rows.struggles())
        assertEquals(ItemStage.FRAGILE, stageOf(rows, Skill.RECOGNITION))
    }

    @Test
    fun `oublie deux fois mais reussi ensuite n est plus a reprendre`() {
        val rows = listOf(row(Skill.RECOGNITION, 30.0, lapses = 2, lastMissed = false))
        assertFalse(rows.struggles())
        assertEquals(ItemStage.SOLID, stageOf(rows, Skill.RECOGNITION))
    }

    @Test
    fun `un seul oubli ne suffit pas pour etre a reprendre`() {
        val rows = listOf(row(Skill.RECOGNITION, 10.0, lapses = 1, lastMissed = true))
        assertFalse(rows.struggles())
        assertEquals(ItemStage.LEARNING, stageOf(rows, Skill.RECOGNITION))
    }

    @Test
    fun `moins de trois jours de memoire est fragile`() {
        assertEquals(ItemStage.FRAGILE, stageOf(listOf(row(Skill.RECOGNITION, 1.5)), Skill.RECOGNITION))
    }
}
