package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinFormatterTest {

    @Test
    fun `a numbered syllable is displayed with its accent`() {
        assertEquals("wài", PinyinFormatter.display("wai4"))
        assertEquals("nǐ hǎo", PinyinFormatter.display("ni3 hao3"))
        assertEquals("nǚ", PinyinFormatter.display("nu:3"))
        // Ton neutre : le chiffre disparaît, la syllabe reste nue.
        assertEquals("ma", PinyinFormatter.display("ma5"))
    }

    @Test
    fun `the tone pad accents the syllable being typed`() {
        assertEquals("wài", PinyinFormatter.applyTone("wai", 4))
        assertEquals("mā", PinyinFormatter.applyTone("ma", 1))
        assertEquals("nǚ", PinyinFormatter.applyTone("nv", 3))
    }

    @Test
    fun `only the last syllable takes the tone`() {
        assertEquals("nǐ hǎo", PinyinFormatter.applyTone("nǐ hao", 3))
        // Le chiffre déjà tapé borne la syllabe autant qu'une espace : on compose à la suite.
        assertEquals("ni3hǎo", PinyinFormatter.applyTone("ni3hao", 3))
    }

    @Test
    fun `a tone posed twice replaces the first`() {
        assertEquals("wái", PinyinFormatter.applyTone("wài", 2))
        // Le ton neutre retire l'accent : c'est de quoi corriger une frappe.
        assertEquals("wai", PinyinFormatter.applyTone("wài", 5))
    }

    @Test
    fun `a tone with nothing to accent leaves the text alone`() {
        assertEquals("", PinyinFormatter.applyTone("", 4))
        assertEquals("ni3 ", PinyinFormatter.applyTone("ni3 ", 4))
    }
}
