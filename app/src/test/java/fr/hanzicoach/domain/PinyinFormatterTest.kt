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

    private fun toned(value: String, tone: Int) = PinyinFormatter.applyTone(value, tone).text

    @Test
    fun `the tone pad accents the syllable being typed`() {
        assertEquals("wài", toned("wai", 4))
        assertEquals("mā", toned("ma", 1))
        assertEquals("nǚ", toned("nv", 3))
    }

    @Test
    fun `the syllable at the end takes the tone while one writes on`() {
        assertEquals("nǐ hǎo", toned("nǐ hao", 3))
        // Le chiffre déjà tapé borne la syllabe autant qu'une espace : on compose à la suite.
        assertEquals("ni3hǎo", toned("ni3hao", 3))
    }

    /**
     * Le curseur ramené en arrière désigne la syllabe à corriger, et la fin de la réponse reste
     * intacte. C'est le seul moyen de rectifier un ton sans tout retaper : le pavé accentuait la
     * dernière syllabe quoi qu'il arrive, si bien que viser `nǐ` changeait `hǎo`.
     */
    @Test
    fun `the cursor picks the syllable to correct`() {
        val edit = PinyinFormatter.applyTone("nǐ hǎo", tone = 2, cursor = 2)
        assertEquals("ní hǎo", edit.text)
        // Le curseur ne bouge pas : la syllabe garde sa longueur, on reste où l'on travaillait.
        assertEquals(2, edit.cursor)
    }

    @Test
    fun `a cursor inside a syllable accents that whole syllable`() {
        // Curseur entre le `w` et le `a` : c'est encore `wai` qu'on désigne, pas une syllabe `w`.
        assertEquals("wài", PinyinFormatter.applyTone("wai", tone = 4, cursor = 1).text)
        // Et rien de ce qui suit n'est perdu au passage.
        assertEquals("wài hǎo", PinyinFormatter.applyTone("wai hǎo", tone = 4, cursor = 1).text)
    }

    /**
     * Le pavé pose le ton sur une syllabe, pas sur la suite de lettres qui l'entoure.
     *
     * `kanjian` n'en fait qu'une aux yeux d'un découpage par lettres : toucher le 4e ton après
     * avoir tapé `jian` reprenait le mot entier et déplaçait l'accent de `kàn`. Aucun mot de deux
     * syllabes n'était donc acceptable au pavé — 看见, 汉语 et 房间 étaient refusés quoi qu'on tape.
     */
    @Test
    fun `the tone pad tells the syllables of a word apart`() {
        assertEquals("kànjiàn", toned("kànjian", 4))
        assertEquals("hànyǔ", toned("hànyu", 3))
        assertEquals("fángjiān", toned("fángjian", 1))
        // Et la première syllabe reste corrigeable : c'est le curseur qui la désigne.
        assertEquals("kǎnjiàn", PinyinFormatter.applyTone("kànjiàn", tone = 3, cursor = 2).text)
    }

    /** Une syllabe encore incomplète garde le ton pour elle, au lieu de le renvoyer en arrière. */
    @Test
    fun `an unfinished syllable does not disturb the one before it`() {
        assertEquals("kànj", toned("kànj", 4))
    }

    @Test
    fun `a tone posed twice replaces the first`() {
        assertEquals("wái", toned("wài", 2))
        // Le ton neutre retire l'accent : c'est de quoi corriger une frappe.
        assertEquals("wai", toned("wài", 5))
    }

    @Test
    fun `a tone with nothing to accent leaves the text alone`() {
        assertEquals("", toned("", 4))
        assertEquals("ni3 ", toned("ni3 ", 4))
        // Curseur après l'espace, donc devant rien : il n'y a aucune syllabe à accentuer.
        assertEquals("nǐ ", PinyinFormatter.applyTone("nǐ ", tone = 4, cursor = 3).text)
    }

    /**
     * Le témoin qui sert à écarter les lectures en double : `dian3` et `diǎn` sont la même
     * lecture, écrites de deux façons. 点 porte une entrée de vocabulaire par niveau où il est
     * enseigné, et la correction annonçait « diǎn ou diǎn » comme si deux lectures s'opposaient.
     */
    @Test
    fun `the accented form is the same for both notations`() {
        assertEquals(PinyinFormatter.display("diǎn"), PinyinFormatter.display("dian3"))
        assertEquals(
            1,
            listOf("dian3", "diǎn", "diǎn").distinctBy(PinyinFormatter::display).size
        )
    }

    /** Les lettres d'une syllabe, puis son ton, comme on compose un mot au pavé. */
    private fun pad(vararg steps: Pair<String, Int>): String =
        steps.fold("") { text, (letters, tone) -> toned(text + letters, tone) }

    /**
     * `nǚ` puis `er` forment les lettres `nver`, qu'on lit `nve` + finale rétroflexe : le second
     * ton réaccentuait le tout et effaçait le premier. Même chose pour `jī` + `e`, `tú` + `an`.
     */
    @Test
    fun `a syllable typed after a toned one keeps the first tone`() {
        assertEquals("nǚ'ér", pad("nv" to 3, "er" to 2))
        assertEquals("jī'è", pad("ji" to 1, "e" to 4))
        assertEquals("tú'àn", pad("tu" to 2, "an" to 4))
        assertEquals(
            PinyinVerdict.Correct,
            PinyinCheck.check(listOf("nǚ’ér"), pad("nv" to 3, "er" to 2), "女儿")
        )
        // Retoucher la syllabe accentuée elle-même ne coupe rien.
        assertEquals("wǎi", toned("wài", 3))
        assertEquals("kànjiàn", pad("kan" to 4, "jian" to 4))
    }

    @Test
    fun `the tone pad puts the tone of 嗯 on its nasal`() {
        assertEquals("ǹg", toned("ng", 4))
        assertEquals("ǹg", PinyinFormatter.display("ng4"))
    }
}
