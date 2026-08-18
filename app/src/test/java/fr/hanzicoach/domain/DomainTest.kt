package fr.hanzicoach.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DomainTest {
    @Test fun `french ignores accents case and whitespace`() = assertEquals("ecole d'ete", AnswerNormalizer.french("  École   d’été "))
    @Test fun `pinyin keeps tones from marks`() { assertEquals("ni3 hao3", AnswerNormalizer.pinyin("Nǐ hǎo")); assertEquals("ni3 hao3", AnswerNormalizer.pinyin("ni3 hao3")) }
    @Test fun `pinyin exercise accepts marks or numbers and rejects wrong tone`() {
        assertTrue(ExerciseEvaluator.pinyin("nǐ hǎo", "ni3 hao3")); assertTrue(ExerciseEvaluator.pinyin("ni3 hao3", "nǐ hǎo")); assertFalse(ExerciseEvaluator.pinyin("ni2 hao3", "nǐ hǎo")); assertFalse(ExerciseEvaluator.pinyin("ni hao", "nǐ hǎo"))
    }
    @Test fun `again increases lapses and schedules soon`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val result = FsrsScheduler().review(LearningState("char-ni", Skill.CHARACTER_WRITING, 10.0, lastReviewAt = now.minusSeconds(86_400)), Rating.AGAIN, now)
        assertEquals(1, result.lapses); assertTrue(result.dueAt.isAfter(now)); assertTrue(result.stabilityDays < 10)
    }
    @Test fun `session gives due questions priority`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val items = (1..30).map { LearningItem("c$it", 1, LearningItem.Kind.CHARACTER) }
        val states = items.take(20).map { LearningState(it.id, Skill.CHARACTER_RECOGNITION, 2.0, dueAt = now.minusSeconds(1), lastReviewAt = now.minusSeconds(200_000)) }
        val plan = SessionComposer().compose(items, states, 15, now)
        assertTrue(plan.questions.count { it.origin == SelectionOrigin.DUE } >= plan.questions.count { it.origin == SelectionOrigin.NEW })
    }
    @Test fun `word waits until component is recognized`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val word = LearningItem("v-nihao", 1, LearningItem.Kind.VOCABULARY, listOf("c-ni", "c-hao"))
        assertTrue(SessionComposer().compose(listOf(word), emptyList(), 15, now).questions.isEmpty())
    }
    @Test fun `stroke detects reverse direction and count`() {
        val expected = listOf(listOf(Point(0f, 0f), Point(1f, 0f)))
        assertEquals(StrokeResult.Error.DIRECTION, StrokeMatcher().validate(expected, listOf(listOf(Point(1f, 0f), Point(0f, 0f)))).error)
        assertEquals(StrokeResult.Error.COUNT, StrokeMatcher().validate(expected, emptyList()).error)
    }
}
