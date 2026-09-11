package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Le découpage en syllabes, dont dépendent la correction du pinyin et le pavé de tons.
 *
 * Ce que ces cas décrivent n'est pas une préférence : c'est l'orthographe du pinyin, qui est
 * conçue pour n'avoir qu'une lecture — d'où l'apostrophe de `xī'ān`.
 */
class PinyinSyllablesTest {

    private fun split(letters: String, vararg breaks: Int) =
        PinyinSyllables.split(letters, breaks.toSet())?.map { letters.substring(it.start, it.end) }

    @Test
    fun `a word is cut where its syllables end`() {
        assertEquals(listOf("kan", "jian"), split("kanjian"))
        assertEquals(listOf("xian", "sheng"), split("xiansheng"))
        assertEquals(listOf("fang", "jian"), split("fangjian"))
        assertEquals(listOf("han", "yu"), split("hanyu"))
        assertEquals(listOf("ni", "hao"), split("nihao"))
    }

    @Test
    fun `a syllable that could pass for two stays one`() {
        assertEquals(listOf("xian"), split("xian"))
        // L'apostrophe du modèle tranche, et c'est à cela qu'elle sert : 西安 est xī'ān.
        assertEquals(listOf("xi", "an"), split("xian", 2))
        // Sans elle, aucune syllabe ne commence par une voyelle : fangan se lit fan-gan.
        assertEquals(listOf("fan", "gan"), split("fangan"))
    }

    @Test
    fun `the retroflex ending belongs to the syllable it follows`() {
        assertEquals(listOf("nar"), split("nar"))
        assertEquals(listOf("yi", "dianr"), split("yidianr"))
        // `er` est une syllabe à elle seule — 二, 而 —, pas un `e` suivi du suffixe.
        assertEquals(listOf("er"), split("er"))
        // Et le suffixe seul est la lecture que le catalogue donne à 儿.
        assertEquals(listOf("r"), split("r"))
    }

    /** Ce qui n'est pas du mandarin est rendu tel quel, plutôt que deviné de travers. */
    @Test
    fun `what the table cannot read is refused rather than guessed`() {
        assertNull(PinyinSyllables.split("zzz"))
    }

    /** Le pavé de tons travaille sur une frappe en cours : la syllabe entamée garde sa place. */
    @Test
    fun `a half-typed syllable is a chunk of its own`() {
        val letters = "kanj"
        assertEquals(
            listOf("kan", "j"),
            PinyinSyllables.splitLeniently(letters).map { letters.substring(it.start, it.end) }
        )
    }
}
