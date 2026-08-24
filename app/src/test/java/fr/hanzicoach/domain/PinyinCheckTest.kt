package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinCheckTest {

    private fun check(typed: String, vararg accepted: String) =
        PinyinCheck.check(accepted.toList(), typed)

    @Test
    fun `the numbered form and the accented form are the same answer`() {
        assertEquals(PinyinVerdict.Correct, check("wai4", "wài"))
        assertEquals(PinyinVerdict.Correct, check("wài", "wài"))
        assertEquals(PinyinVerdict.Correct, check("WAI4", "wai4"))
    }

    @Test
    fun `spacing between syllables is not part of the answer`() {
        assertEquals(PinyinVerdict.Correct, check("ni3 hao3", "nǐhǎo"))
        assertEquals(PinyinVerdict.Correct, check("nǐ hǎo", "ni3hao3"))
        assertEquals(PinyinVerdict.Correct, check("xi1'an1", "xī'ān"))
    }

    /**
     * Un `à` peut arriver composé — un seul caractère — ou décomposé : la lettre, puis l'accent.
     * Certains claviers ne produisent que la seconde forme, et l'accent isolé n'étant pas une
     * lettre, il était ignoré : la réponse passait alors pour une réponse sans ton, et le pinyin
     * accentué était refusé sans que rien à l'écran ne le distingue du pinyin juste.
     */
    @Test
    fun `an accent typed apart from its letter is the same answer`() {
        // La lettre, puis l'accent combinant : U+0300 grave (4e ton), U+030C caron (3e).
        assertEquals(PinyinVerdict.Correct, check("wa\u0300i", "w\u00e0i"))
        assertEquals(PinyinVerdict.Correct, check("ni\u030c ha\u030co", "n\u01d0h\u01ceo"))
        assertEquals(PinyinVerdict.WrongTone, check("wa\u0301i", "w\u00e0i"))
    }

    @Test
    fun `the neutral tone reads the same written or left out`() {
        assertEquals(PinyinVerdict.Correct, check("guo", "guo5"))
        assertEquals(PinyinVerdict.Correct, check("guo5", "guo"))
        assertEquals(PinyinVerdict.Correct, check("ba4ba", "bàba"))
    }

    @Test
    fun `u umlaut is accepted in each of its three spellings`() {
        assertEquals(PinyinVerdict.Correct, check("nv3", "nǚ"))
        assertEquals(PinyinVerdict.Correct, check("nu:3", "nǚ"))
        assertEquals(PinyinVerdict.Correct, check("nǚ", "nv3"))
    }

    @Test
    fun `a right syllable with the wrong tone is told apart`() {
        assertEquals(PinyinVerdict.WrongTone, check("wai3", "wài"))
        assertEquals(PinyinVerdict.WrongTone, check("ni2hao3", "nǐhǎo"))
        // Ton neutre donné là où un ton est attendu : c'est encore le ton qui manque.
        assertEquals(PinyinVerdict.WrongTone, check("wai", "wài"))
    }

    @Test
    fun `another reading altogether is simply wrong`() {
        assertEquals(PinyinVerdict.Wrong, check("wei4", "wài"))
        assertEquals(PinyinVerdict.Wrong, check("", "wài"))
        assertEquals(PinyinVerdict.Wrong, check("   ", "wài"))
    }

    @Test
    fun `a polyphonic character accepts each of its readings`() {
        // 行 : les deux lectures de la liste officielle valent, hors contexte.
        assertEquals(PinyinVerdict.Correct, check("xing2", "xíng", "háng"))
        assertEquals(PinyinVerdict.Correct, check("hang2", "xíng", "háng"))
        assertEquals(PinyinVerdict.WrongTone, check("hang4", "xíng", "háng"))
        assertEquals(PinyinVerdict.Wrong, check("heng2", "xíng", "háng"))
    }
}
