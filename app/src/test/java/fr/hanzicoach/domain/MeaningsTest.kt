package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La mise en forme des gloses du catalogue.
 *
 * Six variantes de ce découpage cohabitaient dans les écrans, si bien que la même entrée
 * s'écrivait différemment selon l'endroit d'où on la regardait. Ce qui est fixé ici, c'est le
 * format — et surtout le comportement devant ce que le catalogue produit réellement : des blancs
 * autour des points-virgules, des entrées vides, et des gloses grammaticales interminables.
 */
class MeaningsTest {

    @Test
    fun `the separators and their spacing are not part of the meanings`() {
        assertEquals(listOf("oiseau", "volatile"), Meanings.parts("oiseau ;  volatile "))
    }

    @Test
    fun `a trailing separator does not produce an empty meaning`() {
        // Le catalogue en produit, et elles se voyaient à l'écran sous la forme d'un séparateur
        // en trop, à la fin d'une ligne qui n'annonçait plus rien.
        assertEquals("oiseau · volatile", Meanings.all("oiseau;volatile;"))
    }

    @Test
    fun `an entry with nothing to say renders as nothing at all`() {
        assertEquals("", Meanings.all(""))
        assertEquals("", Meanings.first(";  ;"))
        assertEquals("", Meanings.summary(""))
        assertEquals("", Meanings.option(""))
    }

    @Test
    fun `the first meaning is the one a thumbnail shows`() {
        assertEquals("oiseau", Meanings.first("oiseau; volatile; piaf"))
    }

    @Test
    fun `a card shows three meanings and stops there`() {
        // Au-delà, la carte devient illisible, et les suivants sont des nuances que le
        // dictionnaire donnera mieux que la révision.
        assertEquals("un · deux · trois", Meanings.summary("un;deux;trois;quatre;cinq"))
    }

    @Test
    fun `the detail sheet is the one place that shows them all`() {
        assertEquals("un · deux · trois · quatre", Meanings.all("un;deux;trois;quatre"))
    }

    // --- La glose d'un choix multiple -----------------------------------------------------------

    @Test
    fun `a short entry keeps every meaning it has`() {
        assertEquals("oiseau · volatile", Meanings.option("oiseau;volatile"))
    }

    @Test
    fun `a grammatical gloss is cut rather than allowed to give itself away`() {
        // Dans un choix multiple, la proposition la plus longue se remarque : si c'est toujours
        // la bonne, la carte se répond sans lire.
        val bavard = "particule structurelle marquant la possession ou la détermination du nom qui suit"
        val option = Meanings.option(bavard)

        assertTrue(option.length <= Meanings.OPTION_WIDTH + 1)
        assertTrue(option.endsWith("…"))
        assertTrue(bavard.startsWith(option.dropLast(1)))
    }

    @Test
    fun `a second meaning that would not fit is left out rather than cut`() {
        val long = "a".repeat(50)
        assertEquals(long, Meanings.option("$long;$long"))
    }

    @Test
    fun `the first meaning is kept even when it alone is too long`() {
        // Rendre une glose vide ferait sauter la carte entière, faute de réponse à proposer.
        assertTrue(Meanings.option("b".repeat(200)).isNotEmpty())
    }

    @Test
    fun `an option never trails a dangling separator`() {
        val option = Meanings.option("c".repeat(Meanings.OPTION_WIDTH - 1) + ", suite;autre")
        assertTrue(option.endsWith("…"))
        assertTrue(!option.dropLast(1).endsWith(",") && !option.dropLast(1).endsWith(" "))
    }
}
