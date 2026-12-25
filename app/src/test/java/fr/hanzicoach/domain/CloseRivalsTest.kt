package fr.hanzicoach.domain

import fr.hanzicoach.domain.CloseRivals.Shape
import fr.hanzicoach.domain.CloseRivals.Word
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseRivalsTest {

    private val seeds = 0 until 50

    // Clés, décompositions et nombres de traits tels que data/decompositions.json et le catalogue
    // les donnent.
    private val tian = Shape("天", "tian1", "大", "⿱一大", 4)
    private val da = Shape("大", "da4", "大", "⿻一人", 3)
    private val tai = Shape("太", "tai4", "大", "⿵大丶", 4)
    private val fu = Shape("夫", "fu1", "大", "⿻一大", 4)
    private val yi = Shape("一", "yi1", "一", null, 1)
    private val er = Shape("二", "er4", "二", "⿱一一", 2)
    private val san = Shape("三", "san1", "一", "⿱一二", 3)
    private val ren = Shape("人", "ren2", "人", null, 2)
    private val renKnow = Shape("认", "ren4", "讠", "⿰讠人", 4)
    private val taHe = Shape("他", "ta1", "亻", "⿰亻也", 5)
    private val taShe = Shape("她", "ta1", "女", "⿰女也", 6)
    private val taThing = Shape("它", "ta1", "宀", "⿱宀匕", 5)
    private val men = Shape("们", "men5", "亻", "⿰亻门", 5)
    private val qingFeeling = Shape("情", "qing2", "忄", "⿰忄青", 11)
    private val qingClear = Shape("晴", "qing2", "日", "⿰日青", 12)
    private val qingAsk = Shape("请", "qing3", "讠", "⿰讠青", 10)
    private val shiBe = Shape("是", "shi4", "日", "⿱日疋", 9)
    private val shiTime = Shape("时", "shi2", "日", "⿰日寸", 7)
    private val ma = Shape("马", "ma3", "马", "⿹？一", 3)
    private val maCode = Shape("码", "ma3", "石", "⿰石马", 8)
    private val xue = Shape("学", "xue2", "子", "⿱⿱⺍冖子", 8)
    private val zi = Shape("字", "zi4", "子", "⿱宀子", 6)

    private val student = Word("学生", "xuéshēng")
    private val school = Word("学校", "xuéxiào")
    private val doctor = Word("医生", "yīshēng")
    private val hours = Word("时间", "shíjiān")
    private val sleep = Word("睡觉", "shuìjiào")

    @Test
    fun `a shared part brings two characters closer`() {
        assertEquals(2, CloseRivals.closeness(tian, da))
        assertEquals(2, CloseRivals.closeness(tian, tai))
        assertEquals(2, CloseRivals.closeness(tian, fu))
        assertEquals(2, CloseRivals.closeness(ren, da))
        assertEquals(2, CloseRivals.closeness(xue, zi))
    }

    @Test
    fun `a character inside another is a shared part`() {
        assertEquals(4, CloseRivals.closeness(ren, renKnow))
        assertEquals(5, CloseRivals.closeness(ma, maCode))
    }

    @Test
    fun `parts are not looked for below the decomposition`() {
        // 人 est dans 大, qui est dans 天 : 天 et 人 n'ont pourtant rien en commun.
        assertEquals(0, CloseRivals.closeness(tian, ren))
    }

    @Test
    fun `a lone stroke shared by both characters does not count`() {
        assertEquals(0, CloseRivals.closeness(tian, san))
        assertEquals(0, CloseRivals.closeness(tian, er))
    }

    @Test
    fun `a stroke that is one of the two characters counts`() {
        assertEquals(2, CloseRivals.closeness(yi, san))
    }

    @Test
    fun `a same reading counts more than the same letters`() {
        assertEquals(5, CloseRivals.closeness(taHe, taShe))
        assertEquals(3, CloseRivals.closeness(taHe, taThing))
        assertEquals(2, CloseRivals.closeness(taHe, men))
        assertEquals(5, CloseRivals.closeness(qingFeeling, qingClear))
        assertEquals(4, CloseRivals.closeness(qingFeeling, qingAsk))
        assertEquals(4, CloseRivals.closeness(shiBe, shiTime))
    }

    @Test
    fun `closeness is the same both ways`() {
        val shapes = listOf(
            tian, da, tai, fu, yi, er, san, ren, renKnow, taHe, taShe, taThing, men,
            qingFeeling, qingClear, qingAsk, shiBe, shiTime, ma, maCode, xue, zi
        )
        for (first in shapes) for (second in shapes) {
            assertEquals(
                "${first.glyph} ${second.glyph}",
                CloseRivals.closeness(first, second),
                CloseRivals.closeness(second, first)
            )
        }
    }

    @Test
    fun `tone digits and tone marks are the same reading`() {
        assertEquals(3, CloseRivals.closeness(yi, Shape("衣", "yī", "衣", "⿱亠？", 6)))
        assertEquals(3, CloseRivals.closeness(Shape("女", "nu:3"), Shape("钕", "nǚ")))
    }

    @Test
    fun `every admitted reading is compared`() {
        assertEquals(3, CloseRivals.closeness(Word("谁", "shéi/shuí"), Word("誰", "shuí")))
        assertEquals(2, CloseRivals.closeness(Word("谁", "shéi/shuí"), Word("水", "shuǐ")))
    }

    @Test
    fun `capitals spaces and punctuation do not change a reading`() {
        assertEquals(3, CloseRivals.closeness(Word("中", "Zhōng"), Word("钟", "zhōng")))
        assertEquals(3, CloseRivals.closeness(Word("甲", "nǚ’ér"), Word("乙", "Nǚ ér")))
        assertEquals(3, CloseRivals.closeness(Word("甲", "hóng-lǜdēng"), Word("乙", "hónglǜdēng")))
    }

    @Test
    fun `two blank readings are not the same reading`() {
        assertEquals(0, CloseRivals.closeness(Shape("一", ""), Shape("二", "")))
    }

    @Test
    fun `words sharing a character are closer`() {
        assertEquals(2, CloseRivals.closeness(student, school))
        assertEquals(2, CloseRivals.closeness(student, doctor))
        assertEquals(0, CloseRivals.closeness(student, hours))
    }

    @Test
    fun `the closest characters are the decoys`() {
        val candidates = listOf(taShe, taThing, men, tian, san, shiBe)
        val drawn = mutableSetOf<Shape>()
        for (seed in seeds) {
            val decoys = CloseRivals.characters(taHe, candidates, 1, Random(seed)) { it }
            assertEquals(1, decoys.size)
            assertTrue(decoys.single().glyph, decoys.single() in setOf(taShe, taThing))
            drawn += decoys
        }
        assertEquals("les deux plus proches sortent tour à tour", setOf(taShe, taThing), drawn)
    }

    @Test
    fun `at equal closeness the nearest stroke count wins`() {
        for (seed in seeds) {
            val decoys = CloseRivals.characters(tian, listOf(da, tai, fu), 1, Random(seed)) { it }
            assertFalse(decoys.single().glyph, da in decoys)
        }
    }

    @Test
    fun `decoys are distinct and as many as possible`() {
        for (seed in seeds) {
            val decoys = CloseRivals.characters(tian, listOf(da, tai), 3, Random(seed)) { it }
            assertEquals(2, decoys.size)
            assertEquals(setOf(da, tai), decoys.toSet())
        }
    }

    @Test
    fun `far candidates fill in when none is close`() {
        val decoys = CloseRivals.characters(tian, listOf(san, er), 2, Random(0)) { it }
        assertEquals(setOf(san, er), decoys.toSet())
    }

    @Test
    fun `no candidate or no decoy asked gives none`() {
        assertTrue(CloseRivals.characters(tian, emptyList<Shape>(), 3) { it }.isEmpty())
        assertTrue(CloseRivals.characters(tian, listOf(da, tai), 0) { it }.isEmpty())
        assertTrue(CloseRivals.words(student, emptyList<Word>(), 3) { it }.isEmpty())
    }

    @Test
    fun `the closest words are the decoys`() {
        for (seed in seeds) {
            val decoys = CloseRivals.words(student, listOf(hours, school, sleep, doctor), 1, Random(seed)) { it }
            assertTrue(decoys.single().hanzi, decoys.single() in setOf(school, doctor))
        }
    }

    @Test
    fun `the candidates come back as given`() {
        data class Row(val id: Long, val shape: Shape)
        val rows = listOf(Row(1, san), Row(2, taShe), Row(3, taThing), Row(4, tian))
        for (seed in seeds) {
            val decoy = CloseRivals.characters(taHe, rows, 1, Random(seed)) { row -> row.shape }.single()
            assertTrue(decoy.toString(), decoy.id in setOf(2L, 3L))
        }
    }
}
