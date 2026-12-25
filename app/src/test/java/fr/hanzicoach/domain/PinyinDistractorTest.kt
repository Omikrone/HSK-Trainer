package fr.hanzicoach.domain

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinDistractorTest {

    private val seeds = 0 until 50

    private fun letters(reading: String) = PinyinFormatter.stripTones(PinyinFormatter.display(reading))

    @Test
    fun `the decoy keeps the letters and changes a tone`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("báitiān", random = Random(seed))!!
            assertNotEquals("báitiān", decoy)
            assertEquals("baitian", letters(decoy))
            assertEquals(PinyinVerdict.WrongTone, PinyinCheck.check(listOf("báitiān"), decoy))
        }
    }

    @Test
    fun `a numbered reading gets a numbered decoy`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("yi1", random = Random(seed))!!
            assertTrue(decoy, decoy in setOf("yi2", "yi3", "yi4"))
        }
    }

    @Test
    fun `only the first of two admitted readings is the model`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("shéi/shuí", random = Random(seed))!!
            assertEquals("shei", letters(decoy))
            assertNotEquals("shéi", decoy)
            assertEquals(PinyinVerdict.WrongTone, PinyinCheck.check(listOf("shéi/shuí"), decoy))
        }
    }

    @Test
    fun `the other reading of a polyphonic character is never a decoy`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("hǎo", listOf("hǎo", "hào"), "好", Random(seed))
            assertNotEquals("hào", decoy)
        }
    }

    @Test
    fun `a third tone is not turned into the second before another third tone`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("nǐhǎo", hanzi = "你好", random = Random(seed))
            assertNotEquals("níhǎo", decoy)
        }
    }

    @Test
    fun `the sandhi of bu is never offered as wrong`() {
        for (seed in seeds) {
            val decoy = PinyinDistractor.of("búkèqi", hanzi = "不客气", random = Random(seed))
            assertNotEquals("bùkèqi", decoy)
        }
    }

    @Test
    fun `a neutral syllable has no decoy`() {
        assertNull(PinyinDistractor.of("ma"))
        assertNull(PinyinDistractor.of(""))
    }

    @Test
    fun `the choices are the right reading and its decoy`() {
        for (seed in seeds) {
            val choices = PinyinDistractor.choices(listOf("báitiān"), random = Random(seed))
            assertEquals(2, choices.size)
            assertTrue("báitiān" in choices)
            val decoy = choices.single { it != "báitiān" }
            assertEquals("baitian", letters(decoy))
        }
    }

    @Test
    fun `without a decoy there is nothing to choose`() {
        assertEquals(emptyList<String>(), PinyinDistractor.choices(listOf("le", "liǎo")))
        assertEquals(emptyList<String>(), PinyinDistractor.choices(emptyList()))
        assertEquals(emptyList<String>(), PinyinDistractor.choices(listOf("ma"), count = 4))
    }

    @Test
    fun `four choices are distinct readings with the same letters`() {
        for (seed in seeds) {
            val choices = PinyinDistractor.choices(listOf("báitiān"), count = 4, random = Random(seed))
            assertEquals(4, choices.size)
            assertEquals(4, choices.toSet().size)
            assertTrue("báitiān" in choices)
            assertTrue(choices.all { letters(it) == "baitian" })
        }
    }

    @Test
    fun `a short word offers only the tones it has`() {
        for (seed in seeds) {
            val choices = PinyinDistractor.choices(listOf("hǎo", "hào"), "好", count = 4, random = Random(seed))
            assertEquals(setOf("hǎo", "hāo", "háo"), choices.toSet())
        }
    }

    @Test
    fun `four choices never offer the sandhi as wrong`() {
        for (seed in seeds) {
            val choices = PinyinDistractor.choices(listOf("nǐhǎo"), "你好", count = 4, random = Random(seed))
            assertTrue("nǐhǎo" in choices)
            assertTrue("níhǎo" !in choices)
        }
    }
}
