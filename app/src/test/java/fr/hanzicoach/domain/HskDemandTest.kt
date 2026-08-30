package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ce que le programme officiel exige d'un caractère.
 *
 * Les cas testés ici sont ceux du vrai standard, chiffres à l'appui : le HSK 1 fait lire 246
 * caractères et n'en fait écrire aucun, dont 95 seront demandés à l'écrit au HSK 2 ; à partir du
 * HSK 3, les 150 caractères à écrire sont pris dans la liste de lecture du même niveau.
 */
class HskDemandTest {

    /** Un caractère du HSK 1 que le standard ne demandera jamais à l'écrit : 什, 么, 儿… */
    @Test
    fun `a character the standard never handwrites is only ever read`() {
        for (goal in 1..LevelProgression.LAST_LEVEL) {
            assertEquals(Skill.RECOGNITION, HskDemand.of(writeLevel = null, goalLevel = goal))
        }
    }

    /**
     * Les 95 caractères du HSK 1 demandés à l'écrit au HSK 2. C'est tout l'objet de l'anticipation :
     * viser le HSK 1 ne fait rien tracer, viser plus haut fait travailler leur tracé dès le HSK 1
     * plutôt que de laisser tomber cent tracés neufs d'un bloc au niveau suivant.
     */
    @Test
    fun `a character handwritten one level later follows the goal, not the current level`() {
        assertEquals(Skill.RECOGNITION, HskDemand.of(writeLevel = 2, goalLevel = 1))
        assertEquals(Skill.WRITING, HskDemand.of(writeLevel = 2, goalLevel = 2))
        assertEquals(Skill.WRITING, HskDemand.of(writeLevel = 2, goalLevel = 6))
    }

    @Test
    fun `from HSK 3 onwards reading and writing are demanded at the same level`() {
        assertEquals(Skill.WRITING, HskDemand.of(writeLevel = 3, goalLevel = 3))
        assertEquals(Skill.RECOGNITION, HskDemand.of(writeLevel = 4, goalLevel = 3))
    }

    /**
     * Sans objectif, on suit le programme entier : c'est le seul repli qui ne fasse pas passer
     * pour « jamais demandé à l'écrit » un caractère que le standard exige bel et bien.
     */
    @Test
    fun `no goal means the whole programme`() {
        assertEquals(LevelProgression.LAST_LEVEL, HskDemand.horizon(0))
        assertEquals(LevelProgression.LAST_LEVEL, HskDemand.horizon(-1))
        assertEquals(2, HskDemand.horizon(2))
    }

    /**
     * Savoir écrire vaut savoir reconnaître. C'est ce qui rend la bascule indolore : les
     * caractères tracés sous l'ancien modèle — 151 par niveau au HSK 1 que le standard ne demande
     * qu'en lecture — comptent tels quels, sans qu'une carte soit reposée pour le constater.
     */
    @Test
    fun `writing satisfies a demand for reading`() {
        val accepted = HskDemand.satisfiedBy(Skill.RECOGNITION)
        assertTrue(Skill.WRITING in accepted)
        assertTrue(Skill.WORD_PRODUCTION in accepted)
        assertTrue(Skill.RECOGNITION in accepted)
    }

    /** L'inverse est faux : désigner une glose parmi quatre ne dit pas qu'on sait tracer. */
    @Test
    fun `reading does not satisfy a demand for writing`() {
        val accepted = HskDemand.satisfiedBy(Skill.WRITING)
        assertEquals(setOf(Skill.WRITING), accepted)
        assertFalse(Skill.RECOGNITION in accepted)
    }
}
