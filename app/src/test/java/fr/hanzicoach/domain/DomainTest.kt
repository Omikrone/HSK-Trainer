package fr.hanzicoach.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DomainTest {
    @Test fun `numbered pinyin is displayed with tone marks`() {
        assertEquals("nǐ hǎo", PinyinFormatter.display("ni3 hao3"))
        assertEquals("yī", PinyinFormatter.display("yi1"))
        assertEquals("liú", PinyinFormatter.display("liu2"))
    }

    @Test fun `french ignores accents case and whitespace`() =
        assertEquals("ecole d'ete", AnswerNormalizer.french("  École   d’été "))

    @Test fun `pinyin keeps tones from marks`() {
        assertEquals("ni3 hao3", AnswerNormalizer.pinyin("Nǐ hǎo"))
        assertEquals("ni3 hao3", AnswerNormalizer.pinyin("ni3 hao3"))
    }

    @Test
    fun `chinese answers ignore keyboard punctuation and spacing`() {
        // Un clavier chinois pose une ponctuation pleine chasse, et un clavier pinyin glisse
        // parfois une espace entre les syllabes : ni l'une ni l'autre n'est une faute de langue.
        assertEquals(AnswerNormalizer.chinese("你好，我"), AnswerNormalizer.chinese("你好, 我"))
        assertEquals("你好吗?", AnswerNormalizer.chinese(" 你 好 吗？ "))
    }

    @Test
    fun `chinese answers stay strict on the characters themselves`() {
        // 在 et 再 se prononcent pareil : les confondre est bien une faute, pas une variante.
        assertNotEquals(AnswerNormalizer.chinese("在"), AnswerNormalizer.chinese("再"))
    }

    @Test fun `again increases lapses and shortens the interval`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val result = FsrsScheduler().review(
            LearningState("char-ni", Skill.WRITING, stabilityDays = 10.0, lastReviewAt = now.minusSeconds(86_400)),
            Rating.AGAIN, now
        )
        assertEquals(1, result.lapses)
        assertTrue(result.dueAt.isAfter(now))
        assertTrue(result.stabilityDays < 10)
    }

    @Test fun `FSRS stability means ninety percent recall`() {
        val reviewed = Instant.parse("2026-01-01T00:00:00Z")
        val state = LearningState("x", Skill.RECOGNITION, stabilityDays = 12.0, lastReviewAt = reviewed)
        assertEquals(.9, state.recallProbability(reviewed.plusSeconds(12 * 86_400)), .000001)
    }

    @Test fun `FSRS v6 uses official initial good stability`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val state = FsrsScheduler().review(LearningState("x", Skill.RECOGNITION), Rating.GOOD, now)
        assertEquals(2.3065, state.stabilityDays, .000001)
        assertEquals(now.plusSeconds(2 * 86_400), state.dueAt)
    }

    @Test fun `easy grades further out than good`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val base = LearningState("x", Skill.RECOGNITION, stabilityDays = 5.0, lastReviewAt = now.minusSeconds(5 * 86_400))
        val good = FsrsScheduler().review(base, Rating.GOOD, now)
        val easy = FsrsScheduler().review(base, Rating.EASY, now)
        assertTrue("EASY doit produire une stabilité supérieure à GOOD", easy.stabilityDays > good.stabilityDays)
    }

    @Test fun `mastery threshold is three weeks of stability`() {
        assertFalse(LearningState("x", Skill.WRITING, stabilityDays = 20.9).isMastered)
        assertTrue(LearningState("x", Skill.WRITING, stabilityDays = 21.0).isMastered)
    }
}
