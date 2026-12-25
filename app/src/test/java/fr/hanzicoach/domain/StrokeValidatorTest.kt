package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les tracés sont synthétiques : on part de la médiane attendue et on la déforme de façon
 * contrôlée. C'est ce qui permet d'affirmer qu'un écart donné est accepté ou refusé, plutôt
 * que de constater après coup sur l'appareil.
 */
class StrokeValidatorTest {

    /** 一 : un trait horizontal unique, du centre gauche au centre droit. */
    private val horizontal = listOf(Point(.1f, .5f), Point(.9f, .5f))

    /** 十 : horizontale puis verticale. */
    private val cross = listOf(
        listOf(Point(.1f, .5f), Point(.9f, .5f)),
        listOf(Point(.5f, .1f), Point(.5f, .9f))
    )

    private val validator = StrokeValidator()

    /** Échantillonne une droite comme le ferait un doigt : plusieurs points intermédiaires. */
    private fun sample(from: Point, to: Point, steps: Int = 12) = (0..steps).map { step ->
        val t = step.toFloat() / steps
        Point(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
    }

    @Test
    fun `a faithful stroke is accepted`() {
        val drawn = sample(Point(.1f, .5f), Point(.9f, .5f))
        assertEquals(StrokeVerdict.Accepted, validator.validate(listOf(horizontal), 0, drawn))
    }

    @Test
    fun `a slightly wobbly stroke is still accepted`() {
        // Un tracé humain n'est jamais rectiligne : quelques pour cent d'écart doivent passer.
        val drawn = sample(Point(.12f, .53f), Point(.88f, .47f))
        assertEquals(StrokeVerdict.Accepted, validator.validate(listOf(horizontal), 0, drawn))
    }

    @Test
    fun `the same stroke drawn backwards reports a direction error`() {
        val drawn = sample(Point(.9f, .5f), Point(.1f, .5f))
        assertEquals(StrokeVerdict.WrongDirection, validator.validate(listOf(horizontal), 0, drawn))
    }

    @Test
    fun `drawing the second stroke first reports an order error naming it`() {
        val vertical = sample(Point(.5f, .1f), Point(.5f, .9f))
        val verdict = validator.validate(cross, 0, vertical)
        assertEquals(StrokeVerdict.WrongOrder(1), verdict)
    }

    @Test
    fun `a stroke somewhere else entirely is rejected as too far`() {
        val drawn = sample(Point(.05f, .05f), Point(.2f, .1f))
        assertEquals(StrokeVerdict.TooFar, validator.validate(listOf(horizontal), 0, drawn))
    }

    @Test
    fun `a stroke covering only part of the model is rejected`() {
        // Chacun de ses points est proche du modèle : sans la symétrie de l'écart de forme,
        // ce quart de trait passerait pour un trait complet.
        val drawn = sample(Point(.1f, .5f), Point(.3f, .5f))
        assertEquals(StrokeVerdict.TooFar, validator.validate(listOf(horizontal), 0, drawn))
    }

    /** Médiane réelle de 一 (Make Me a Hanzi), dont les sommets ne sont pas également répartis. */
    private val yi = listOf(
        listOf(121 to 393, 193 to 372, 417 to 402, 827 to 434, 920 to 401)
            .map { (x, y) -> Point(x / 1024f, (900 - y) / 1024f) }
    )

    private fun segment(from: Point, to: Point, steps: Int = 20) =
        (0..steps).map { Point(from.x + (to.x - from.x) * it / steps, from.y + (to.y - from.y) * it / steps) }

    @Test
    fun `half of a long stroke is not the stroke`() {
        val start = yi[0].first()
        val end = yi[0].last()
        val half = segment(start, Point(start.x + (end.x - start.x) * .55f, .49f))
        assertNotEquals(StrokeVerdict.Accepted, StrokeValidator().validate(yi, 0, half))
        // Le trait entier, lui, passe toujours.
        assertEquals(StrokeVerdict.Accepted, StrokeValidator().validate(yi, 0, segment(start, end)))
    }

    @Test
    fun `tolerance scales with stroke length so short strokes stay drawable`() {
        // Le point de 主 : un trait très court, qu'une tolérance proportionnelle seule rendrait
        // impossible à tracer. Le plancher doit le sauver.
        val dot = listOf(Point(.5f, .2f), Point(.52f, .24f))
        val drawn = sample(Point(.49f, .19f), Point(.53f, .25f), steps = 4)
        assertEquals(StrokeVerdict.Accepted, validator.validate(listOf(dot), 0, drawn))
    }

    @Test
    fun `a long stroke does not accept an equally large absolute error`() {
        // Le même écart absolu qui passe sur un point doit être refusé sur un long balayage
        // seulement s'il dépasse la proportion tolérée : ici on décale d'un quart de hauteur.
        val drawn = sample(Point(.1f, .75f), Point(.9f, .75f))
        assertTrue(validator.validate(listOf(horizontal), 0, drawn) is StrokeVerdict.TooFar)
    }

    @Test
    fun `a single point gesture is rejected rather than crashing`() {
        assertEquals(StrokeVerdict.TooFar, validator.validate(listOf(horizontal), 0, listOf(Point(.5f, .5f))))
    }

    @Test
    fun `an index beyond the character is rejected rather than crashing`() {
        val drawn = sample(Point(.1f, .5f), Point(.9f, .5f))
        assertEquals(StrokeVerdict.TooFar, validator.validate(listOf(horizontal), 7, drawn))
    }
}

class GradeEstimatorTest {

    @Test
    fun `a clean answer is good, however long it took`() {
        // Sans seuil (hors révision), le temps ne note rien : trois secondes ou trois minutes, la
        // carte a été retrouvée sans aide, et c'est tout ce que la note dit.
        val quick = Attempt(strokeCount = 4, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 3_000)
        val slow = Attempt(strokeCount = 4, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 120_000)
        assertEquals(Rating.GOOD, GradeEstimator.estimate(quick))
        assertEquals(Rating.GOOD, GradeEstimator.estimate(slow))
    }

    @Test
    fun `a long character laboured over is no longer penalised for it`() {
        // Un caractère de huit traits tracé en trente secondes : appliqué, pas hésitant.
        val attempt = Attempt(strokeCount = 8, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 30_000)
        assertEquals(Rating.GOOD, GradeEstimator.estimate(attempt))
    }

    @Test
    fun `one slip on a long character is only hard`() {
        // Une hésitation sur vingt traits n'est pas un oubli.
        val attempt = Attempt(strokeCount = 20, wrongStrokes = 1, hintsUsed = 0, elapsedMillis = 20_000)
        assertEquals(Rating.HARD, GradeEstimator.estimate(attempt))
    }

    @Test
    fun `the same slip count on a short character means it was not recalled`() {
        val attempt = Attempt(strokeCount = 2, wrongStrokes = 1, hintsUsed = 0, elapsedMillis = 4_000)
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(attempt))
    }

    @Test
    fun `revealing the answer is always again whatever the timings`() {
        val attempt = Attempt(strokeCount = 4, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 100, revealed = true)
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(attempt))
    }

    @Test
    fun `one failed check on a whole character is only hard whatever its length`() {
        // Un essai raté n'est pas un oubli : c'est ce que la relecture du modèle sert à corriger.
        val short = Attempt(strokeCount = 2, wrongStrokes = 1, hintsUsed = 0, elapsedMillis = 8_000, failedChecks = 1)
        val long = Attempt(strokeCount = 20, wrongStrokes = 1, hintsUsed = 0, elapsedMillis = 40_000, failedChecks = 1)
        assertEquals(Rating.HARD, GradeEstimator.estimate(short))
        assertEquals(Rating.HARD, GradeEstimator.estimate(long))
    }

    /**
     * Un ton manqué n'est pas une lecture manquée : la carte le facture moitié prix.
     *
     * Retrouver `ke qi` devant 客气 et se tromper de ton, c'est savoir la moitié de ce que la carte
     * demande. Trois essais de ce genre envoyaient pourtant la carte au rattrapage, exactement
     * comme trois lectures fausses.
     */
    @Test
    fun `a tone slip costs half of a missed reading`() {
        fun pinyin(failed: Int = 0, slips: Int = 0) = Attempt(
            strokeCount = 3, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 9_000,
            failedChecks = failed, toneSlips = slips
        )
        // Une erreur reste une erreur : la carte ne peut plus être « juste du premier coup ».
        assertEquals(Rating.HARD, GradeEstimator.estimate(pinyin(slips = 1)))
        // Là où trois lectures fausses valent un oubli, il faut six tons manqués.
        assertEquals(Rating.HARD, GradeEstimator.estimate(pinyin(slips = 5)))
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(pinyin(slips = 6)))
        // Les deux comptes s'ajoutent : deux lectures fausses et deux tons manqués font trois.
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(pinyin(failed = 2, slips = 2)))
    }

    /**
     * Une lecture retrouvée ne retombe pas à rien parce que le ton n'est jamais venu.
     *
     * La carte de prononciation n'a pas de moyen terme : elle se quitte juste ou fausse. Écrire
     * `xiansheng` sans retrouver le premier ton, puis demander la réponse, c'était pourtant savoir
     * la moitié de ce que la carte demande — et la moitié qui manque est celle qu'on vient
     * d'apprendre en lisant la correction.
     */
    @Test
    fun `syllables found keep the card off the bottom grade`() {
        fun pinyin(slips: Int = 0, failed: Int = 0, revealed: Boolean = false, found: Boolean = true) =
            Attempt(
                strokeCount = 3, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 9_000,
                revealed = revealed, failedChecks = failed, toneSlips = slips, readingFound = found
            )
        // Huit tons manqués, ou quatre lectures fausses avant de trouver : la carte reste « avec
        // de l'aide » au lieu de tomber à « à revoir ».
        assertEquals(Rating.HARD, GradeEstimator.estimate(pinyin(slips = 8)))
        assertEquals(Rating.HARD, GradeEstimator.estimate(pinyin(failed = 4)))
        // Abandon compris : les syllabes étaient là.
        assertEquals(Rating.HARD, GradeEstimator.estimate(pinyin(revealed = true, slips = 2)))
        // Sans elles, renoncer reste un oubli.
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(pinyin(revealed = true, found = false)))
    }

    @Test
    fun `three failed checks mean the character was not recalled`() {
        val attempt = Attempt(strokeCount = 12, wrongStrokes = 3, hintsUsed = 1, elapsedMillis = 60_000, failedChecks = 3)
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(attempt))
    }

    @Test
    fun `hints count against the grade even when every stroke lands`() {
        val attempt = Attempt(strokeCount = 10, wrongStrokes = 0, hintsUsed = 1, elapsedMillis = 5_000)
        assertEquals(Rating.HARD, GradeEstimator.estimate(attempt))
    }

    /**
     * Juste, sans aide et sous le seuil de l'exercice : la carte est « facile ».
     *
     * Le seuil est compris. Une durée négative vient d'une horloge déréglée, pas d'une réponse
     * éclair : elle ne compte pas comme rapide.
     */
    @Test
    fun `a clean answer under the exercise threshold is easy`() {
        fun clean(elapsed: Long, fast: Long? = 5_000L) = Attempt(
            strokeCount = 4, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = elapsed, fastMillis = fast
        )
        assertEquals(Rating.EASY, GradeEstimator.estimate(clean(3_000L)))
        assertEquals(Rating.EASY, GradeEstimator.estimate(clean(5_000L)))
        assertEquals(Rating.GOOD, GradeEstimator.estimate(clean(5_001L)))
        // Sans seuil (première note, reprise, entraînement), la vitesse ne dit rien.
        assertEquals(Rating.GOOD, GradeEstimator.estimate(clean(1_000L, fast = null)))
        assertEquals(Rating.GOOD, GradeEstimator.estimate(clean(-1L)))
    }

    @Test
    fun `speed never makes up for an error`() {
        // Toutes ces réponses tombent largement sous le seuil : aucune ne devient « facile ».
        fun quick(
            strokes: Int = 10, wrong: Int = 0, hints: Int = 0, failed: Int = 0, slips: Int = 0,
            revealed: Boolean = false, found: Boolean = false
        ) = Attempt(
            strokeCount = strokes, wrongStrokes = wrong, hintsUsed = hints, elapsedMillis = 1_000L,
            revealed = revealed, failedChecks = failed, toneSlips = slips, readingFound = found,
            fastMillis = 60_000L
        )
        assertEquals(Rating.HARD, GradeEstimator.estimate(quick(hints = 1)))
        assertEquals(Rating.HARD, GradeEstimator.estimate(quick(strokes = 20, wrong = 1)))
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(quick(strokes = 2, wrong = 1)))
        assertEquals(Rating.HARD, GradeEstimator.estimate(quick(failed = 1, wrong = 1)))
        assertEquals(Rating.HARD, GradeEstimator.estimate(quick(slips = 1)))
        assertEquals(Rating.AGAIN, GradeEstimator.estimate(quick(revealed = true)))
        // Le plancher des syllabes trouvées tient, sans monter plus haut.
        assertEquals(Rating.HARD, GradeEstimator.estimate(quick(revealed = true, found = true)))
    }

    @Test
    fun `the threshold follows what the exercise asks to produce`() {
        // Un choix parmi quatre se fait d'un toucher, quelle que soit la longueur du mot.
        assertEquals(
            GradeEstimator.fastMillis(Skill.RECOGNITION, 1),
            GradeEstimator.fastMillis(Skill.RECOGNITION, 10)
        )
        // Le reste grandit avec ce qu'il y a à tracer ou à taper.
        for (skill in listOf(Skill.TONE, Skill.WRITING, Skill.WORD_PRODUCTION, Skill.CLOZE)) {
            assertTrue(skill.name, GradeEstimator.fastMillis(skill, 10) > GradeEstimator.fastMillis(skill, 2))
        }
        // Chaque case de plus d'un mot écrit se ferme par un « Continuer » : elle compte.
        assertTrue(
            GradeEstimator.fastMillis(Skill.WORD_PRODUCTION, 10, parts = 2) >
                GradeEstimator.fastMillis(Skill.WORD_PRODUCTION, 10, parts = 1)
        )
        // Un caractère seul n'a pas de cases.
        assertEquals(
            GradeEstimator.fastMillis(Skill.WRITING, 10, parts = 2),
            GradeEstimator.fastMillis(Skill.WRITING, 10, parts = 1)
        )
        // Une taille nulle ne rend pas le seuil plus sévère qu'un seul élément.
        for (skill in Skill.values()) {
            assertEquals(skill.name, GradeEstimator.fastMillis(skill, 1), GradeEstimator.fastMillis(skill, 0))
        }
    }

    @Test
    fun `a reply touched among proposals has nothing left to type`() {
        // Un ton choisi parmi quatre se fait d'un toucher, comme un sens, quelle que soit la longueur.
        assertEquals(
            GradeEstimator.fastMillis(Skill.RECOGNITION, 1),
            GradeEstimator.fastMillis(Skill.TONE, 3, choices = true)
        )
        assertTrue(
            GradeEstimator.fastMillis(Skill.TONE, 1, choices = true) < GradeEstimator.fastMillis(Skill.TONE, 1)
        )
        // La phrase se lit toujours en entier : seul le mot à taper devient un toucher.
        assertEquals(
            GradeEstimator.fastMillis(Skill.CLOZE, 1, choices = true),
            GradeEstimator.fastMillis(Skill.CLOZE, 3, choices = true)
        )
        assertTrue(
            GradeEstimator.fastMillis(Skill.CLOZE, 3, choices = true) < GradeEstimator.fastMillis(Skill.CLOZE, 3)
        )
        // Les exercices qui n'ont jamais de propositions gardent leur seuil.
        for (skill in listOf(Skill.RECOGNITION, Skill.WRITING, Skill.WORD_PRODUCTION)) {
            assertEquals(
                skill.name,
                GradeEstimator.fastMillis(skill, 10),
                GradeEstimator.fastMillis(skill, 10, choices = true)
            )
        }
    }

    @Test
    fun `pairs are timed by the number of links`() {
        // Quatre liens à faire laissent deux secondes chacun.
        assertEquals(8_000L, GradeEstimator.fastMillis(Skill.RECOGNITION, 4, pairs = true))
        assertTrue(
            GradeEstimator.fastMillis(Skill.RECOGNITION, 5, pairs = true) >
                GradeEstimator.fastMillis(Skill.RECOGNITION, 4, pairs = true)
        )
        // Seul le sens se révise en paires : les autres exercices gardent leur seuil.
        for (skill in listOf(Skill.TONE, Skill.WRITING, Skill.WORD_PRODUCTION, Skill.CLOZE)) {
            assertEquals(
                skill.name,
                GradeEstimator.fastMillis(skill, 4),
                GradeEstimator.fastMillis(skill, 4, pairs = true)
            )
        }
    }
}
