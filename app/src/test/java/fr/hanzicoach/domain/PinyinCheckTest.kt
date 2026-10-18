package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinCheckTest {

    private fun check(typed: String, vararg accepted: String) =
        PinyinCheck.check(accepted.toList(), typed)

    private fun checkOf(hanzi: String, typed: String, vararg accepted: String) =
        PinyinCheck.check(accepted.toList(), typed, hanzi)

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

    /**
     * 不 et 一 changent de ton selon ce qui suit, et le catalogue écrit le résultat : 不客气 y est
     * `bú kèqi`. L'application, elle, enseigne `bù` et `yī` — elle refusait donc la lecture
     * qu'elle avait apprise, en annonçant une faute de ton dont rien n'expliquait la règle.
     */
    @Test
    fun `the tone of a sandhi character is accepted either way`() {
        assertEquals(PinyinVerdict.Correct, checkOf("不客气", "bù kè qi", "bú kèqi"))
        assertEquals(PinyinVerdict.Correct, checkOf("不客气", "bú kèqi", "bú kèqi"))
        assertEquals(PinyinVerdict.Correct, checkOf("一点儿", "yī diǎnr", "yìdiǎnr"))
        assertEquals(PinyinVerdict.Correct, checkOf("一下", "yí xià", "yíxià"))
        // La liberté s'arrête à la première syllabe : le reste du mot se dit comme il se dit.
        assertEquals(PinyinVerdict.WrongTone, checkOf("不客气", "bù kě qi", "bú kèqi"))
        // Et au ton neutre, qui reste une réponse à part entière.
        assertEquals(PinyinVerdict.WrongTone, checkOf("不客气", "bù kè qì", "bú kèqi"))
        // 不 ne se lit ni au premier ni au troisième ton.
        assertEquals(PinyinVerdict.WrongTone, checkOf("不客气", "bǔ kèqi", "bú kèqi"))
        // Un mot ordinaire qui commence par les mêmes lettres n'y gagne aucune liberté.
        assertEquals(PinyinVerdict.WrongTone, checkOf("已经", "yìjīng", "yǐjīng"))
    }

    /**
     * Le sandhi vient de ce qui suit le caractère. Isolé, il n'a rien à sa suite : la carte 一 du
     * HSK 1 enseigne `yī`, et l'accepter au deuxième ou au quatrième ton reviendrait à ne plus
     * interroger la seule chose qu'elle demande.
     */
    @Test
    fun `an isolated sandhi character keeps its own tone`() {
        assertEquals(PinyinVerdict.Correct, checkOf("一", "yī", "yī"))
        assertEquals(PinyinVerdict.WrongTone, checkOf("一", "yì", "yī"))
        assertEquals(PinyinVerdict.WrongTone, checkOf("一", "yí", "yī"))
        assertEquals(PinyinVerdict.Correct, checkOf("不", "bù", "bù"))
        assertEquals(PinyinVerdict.WrongTone, checkOf("不", "bú", "bù"))
    }

    /**
     * La finale rétroflexe s'écrit `-r` collé ou `-er` en toutes lettres : deux notations du même
     * son. Le catalogue retient la première, y compris pour le caractère 儿 seul, dont la lecture y
     * est `r` — alors qu'isolé, il se prononce et s'écrit `ér`.
     */
    @Test
    fun `a retroflex ending is accepted written out in full`() {
        assertEquals(PinyinVerdict.Correct, check("nǎr", "nǎr"))
        assertEquals(PinyinVerdict.Correct, check("nǎér", "nǎr"))
        assertEquals(PinyinVerdict.Correct, check("nǎer", "nǎr"))
        assertEquals(PinyinVerdict.Correct, check("na3er2", "nǎr"))
        assertEquals(PinyinVerdict.Correct, check("yìdiǎnér", "yìdiǎnr"))
        // Le caractère 儿 lui-même, dont le catalogue ne connait que le suffixe.
        assertEquals(PinyinVerdict.Correct, check("r", "r"))
        assertEquals(PinyinVerdict.Correct, check("ér", "r"))
        assertEquals(PinyinVerdict.Correct, check("er", "r"))
        assertEquals(PinyinVerdict.Correct, check("er2", "r"))
    }

    /**
     * Ce qui vaut pour la finale ne vaut pas pour la syllabe : `er` est un mot à elle seule, et
     * l'ouvrir à `r` reviendrait à ne plus rien demander de 二, 而 ou 女儿.
     */
    @Test
    fun `the syllable er is not the retroflex ending`() {
        assertEquals(PinyinVerdict.WrongTone, check("ér", "èr"))
        assertEquals(PinyinVerdict.Wrong, check("r", "èr"))
        assertEquals(PinyinVerdict.Wrong, check("nǚr", "nǚ'ér"))
        assertEquals(PinyinVerdict.Correct, check("nǚér", "nǚ'ér"))
    }

    /** Un ton manqué sur une réponse développée reste un ton manqué, pas une lecture fausse. */
    @Test
    fun `a wrong tone on a written-out retroflex is still a wrong tone`() {
        assertEquals(PinyinVerdict.WrongTone, check("nàer", "nǎr"))
        assertEquals(PinyinVerdict.WrongTone, check("nǎèr", "nǎr"))
    }

    /**
     * Le ton appartient à sa syllabe, pas à un rang dans une liste.
     *
     * 先生 se lit `xiānsheng` : premier ton sur la première syllabe, rien sur la seconde. Les tons
     * étant comparés dans leur seul ordre d'apparition, `xiansheng1` rendait la même liste `[1]`
     * que le modèle — inverser les deux tonalités passait donc pour une réponse juste.
     */
    @Test
    fun `a tone belongs to its own syllable`() {
        assertEquals(PinyinVerdict.Correct, check("xiānsheng", "xiānsheng"))
        assertEquals(PinyinVerdict.Correct, check("xian1sheng", "xiānsheng"))
        assertEquals(PinyinVerdict.WrongTone, check("xiansheng1", "xiānsheng"))
        assertEquals(PinyinVerdict.WrongTone, check("xian sheng1", "xiānsheng"))
        // Un ton donné là où le modèle n'en veut pas reste une faute de ton.
        assertEquals(PinyinVerdict.WrongTone, check("xiānshēng", "xiānsheng"))
    }

    /** Un mot de deux syllabes porte deux tons, et chacun sur la sienne. */
    @Test
    fun `each syllable of a word carries its own tone`() {
        assertEquals(PinyinVerdict.Correct, check("kànjiàn", "kànjiàn"))
        assertEquals(PinyinVerdict.Correct, check("kan4jian4", "kànjiàn"))
        assertEquals(PinyinVerdict.Correct, check("kàn jiàn", "kànjiàn"))
        assertEquals(PinyinVerdict.Correct, check("hànyǔ", "Hànyǔ"))
        assertEquals(PinyinVerdict.Correct, check("fáng jiān", "fángjiān"))
        // L'accent posé sur la mauvaise syllabe est une faute de ton, pas une lecture fausse.
        assertEquals(PinyinVerdict.WrongTone, check("kànjian", "kànjiàn"))
        assertEquals(PinyinVerdict.WrongTone, check("hǎnyu", "Hànyǔ"))
    }

    /**
     * Une lecture que l'inventaire des syllabes ne sait pas lire retombe sur la comparaison par
     * ordre : la tolérance d'avant vaut mieux que refuser une réponse juste.
     */
    @Test
    fun `a reading the syllable table cannot read is still compared`() {
        assertEquals(PinyinVerdict.Correct, check("zzz1", "zzz1"))
        assertEquals(PinyinVerdict.WrongTone, check("zzz2", "zzz1"))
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

    /** 谁 et 熟 réunissent deux lectures dans une entrée : chacune vaut, aucune n'est un mot de deux syllabes. */
    @Test
    fun `either reading of a two-reading entry is the answer`() {
        assertEquals(PinyinVerdict.Correct, checkOf("谁", "shéi", "shéi/shuí"))
        assertEquals(PinyinVerdict.Correct, checkOf("谁", "shui2", "shéi/shuí"))
        assertEquals(PinyinVerdict.Correct, checkOf("熟", "shou2", "shú/shóu"))
        assertEquals(PinyinVerdict.WrongTone, checkOf("谁", "shei4", "shéi/shuí"))
        assertEquals(PinyinVerdict.Wrong, checkOf("谁", "sheishui", "shéi/shuí"))
    }

    @Test
    fun `the nasal of 嗯 carries its tone`() {
        assertEquals(PinyinVerdict.Correct, checkOf("嗯", "ng4", "ǹg"))
        assertEquals(PinyinVerdict.Correct, checkOf("嗯", "ǹg", "ǹg"))
        assertEquals(PinyinVerdict.WrongTone, checkOf("嗯", "ńg", "ǹg"))
        assertEquals(PinyinVerdict.Wrong, checkOf("嗯", "g", "ǹg"))
    }

    @Test
    fun `pinyin typed in full width is the same answer`() {
        assertEquals(PinyinVerdict.Correct, check("ｎｉ３ｈａｏ３", "nǐ hǎo"))
    }
}
