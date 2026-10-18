package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le tracé libre se juge sur la ressemblance d'ensemble : ces cas fixent ce qui doit passer —
 * un caractère juste écrit un peu petit, dans un ordre personnel, un trait à l'envers — et ce
 * qui ne doit pas — un trait manquant, un trait ailleurs.
 */
class CharacterValidatorTest {

    /** 十 : horizontale puis verticale. */
    private val cross = listOf(
        listOf(Point(.1f, .5f), Point(.9f, .5f)),
        listOf(Point(.5f, .1f), Point(.5f, .9f))
    )

    private val validator = CharacterValidator()

    private fun sample(from: Point, to: Point, steps: Int = 12) = (0..steps).map { step ->
        val t = step.toFloat() / steps
        Point(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
    }

    private val horizontal get() = sample(Point(.1f, .5f), Point(.9f, .5f))
    private val vertical get() = sample(Point(.5f, .1f), Point(.5f, .9f))

    @Test
    fun `a faithful character is accepted`() {
        val verdict = validator.validate(cross, listOf(horizontal, vertical))
        assertTrue("$verdict", verdict is CharacterVerdict.Accepted)
    }

    @Test
    fun `a wobbly hand is still accepted`() {
        // Personne n'écrit au cordeau : quelques pour cent d'écart sur chaque trait doivent passer.
        val drawn = listOf(
            sample(Point(.13f, .53f), Point(.88f, .46f)),
            sample(Point(.52f, .13f), Point(.47f, .87f))
        )
        assertTrue(validator.validate(cross, drawn) is CharacterVerdict.Accepted)
    }

    @Test
    fun `a smaller character drawn off centre is accepted`() {
        // Le recalage global est ce qui distingue « écrit un peu petit » de « mal écrit ».
        val drawn = listOf(
            sample(Point(.2f, .45f), Point(.8f, .45f)),
            sample(Point(.5f, .15f), Point(.5f, .75f))
        )
        assertTrue(validator.validate(cross, drawn) is CharacterVerdict.Accepted)
    }

    @Test
    fun `an unusual stroke order is accepted but reported`() {
        val verdict = validator.validate(cross, listOf(vertical, horizontal))
        assertEquals(2, (verdict as CharacterVerdict.Accepted).orderErrors)
    }

    @Test
    fun `a stroke drawn backwards is accepted but reported`() {
        val backwards = sample(Point(.9f, .5f), Point(.1f, .5f))
        val verdict = validator.validate(cross, listOf(backwards, vertical))
        assertEquals(1, (verdict as CharacterVerdict.Accepted).reversedStrokes)
    }

    @Test
    fun `a missing stroke is reported as a stroke count`() {
        assertEquals(
            CharacterVerdict.WrongStrokeCount(1, 2),
            validator.validate(cross, listOf(horizontal))
        )
    }

    @Test
    fun `an extra stroke is reported as a stroke count`() {
        val verdict = validator.validate(cross, listOf(horizontal, vertical, horizontal))
        assertEquals(CharacterVerdict.WrongStrokeCount(3, 2), verdict)
    }

    @Test
    fun `an empty square is reported rather than accepted`() {
        assertEquals(CharacterVerdict.WrongStrokeCount(0, 2), validator.validate(cross, emptyList()))
    }

    @Test
    fun `the right number of strokes somewhere else is rejected`() {
        val elsewhere = listOf(horizontal, sample(Point(.05f, .05f), Point(.15f, .15f)))
        val verdict = validator.validate(cross, elsewhere)
        assertTrue("$verdict", verdict is CharacterVerdict.Rejected)
    }

    @Test
    fun `a character reduced to a corner scribble is rejected`() {
        // Le recalage est borné : il corrige une main, il ne sauve pas un gribouillis.
        val scribble = listOf(
            sample(Point(.05f, .1f), Point(.15f, .1f)),
            sample(Point(.1f, .05f), Point(.1f, .15f))
        )
        assertTrue(validator.validate(cross, scribble) is CharacterVerdict.Rejected)
    }

    /**
     * Chaque trait arrêté à mi-course : le recalage, qui agrandit un tracé un peu petit, en faisait
     * un caractère juste du premier coup.
     */
    @Test
    fun `a character whose strokes all stop halfway is rejected`() {
        val halfway = listOf(
            sample(Point(.2f, .5f), Point(.5f, .5f)),
            sample(Point(.5f, .2f), Point(.5f, .5f))
        )
        assertTrue(validator.validate(cross, halfway) is CharacterVerdict.Rejected)
        // 一 seul, coupé de moitié : rien d'autre dans le carré pour trahir le recalage.
        val yi = listOf(sample(Point(.2f, .5f), Point(.8f, .5f)))
        assertTrue(validator.validate(yi, listOf(sample(Point(.2f, .5f), Point(.5f, .5f)))) is CharacterVerdict.Rejected)
        assertTrue(validator.validate(yi, listOf(sample(Point(.25f, .5f), Point(.75f, .5f)))) is CharacterVerdict.Accepted)
    }

    @Test
    fun `a dot tapped rather than dragged is not a crash`() {
        // 主 : un point se pose d'une tape, donc arrive comme un trait d'un seul point.
        val dotted = listOf(listOf(Point(.5f, .2f)), horizontal)
        assertTrue(validator.validate(cross, dotted) is CharacterVerdict.Rejected)
    }
}
