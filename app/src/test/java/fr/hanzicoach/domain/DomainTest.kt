package fr.hanzicoach.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DomainTest {
    @Test fun `numbered pinyin is displayed with tone marks`() { assertEquals("nǐ hǎo", PinyinFormatter.display("ni3 hao3")); assertEquals("yī", PinyinFormatter.display("yi1")); assertEquals("liú", PinyinFormatter.display("liu2")) }
    @Test fun `french ignores accents case and whitespace`() = assertEquals("ecole d'ete", AnswerNormalizer.french("  École   d’été "))
    @Test fun `pinyin keeps tones from marks`() { assertEquals("ni3 hao3", AnswerNormalizer.pinyin("Nǐ hǎo")); assertEquals("ni3 hao3", AnswerNormalizer.pinyin("ni3 hao3")) }
    @Test fun `pinyin exercise accepts marks or numbers and rejects wrong tone`() {
        assertTrue(ExerciseEvaluator.pinyin("nǐ hǎo", "ni3 hao3")); assertTrue(ExerciseEvaluator.pinyin("ni3hao3", "nǐ hǎo")); assertTrue(ExerciseEvaluator.pinyin("xi1'an1", "xī ān")); assertFalse(ExerciseEvaluator.pinyin("ni2 hao3", "nǐ hǎo")); assertFalse(ExerciseEvaluator.pinyin("ni hao", "nǐ hǎo"))
    }
    @Test fun `again increases lapses and schedules soon`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val result = FsrsScheduler().review(LearningState("char-ni", Skill.CHARACTER_WRITING, 10.0, lastReviewAt = now.minusSeconds(86_400)), Rating.AGAIN, now)
        assertEquals(1, result.lapses); assertTrue(result.dueAt.isAfter(now)); assertTrue(result.stabilityDays < 10)
    }
    @Test fun `FSRS stability means ninety percent recall`() {
        val reviewed = Instant.parse("2026-01-01T00:00:00Z")
        val state = LearningState("x", Skill.VOCAB_MEANING, stabilityDays = 12.0, lastReviewAt = reviewed)
        assertEquals(.9, state.recallProbability(reviewed.plusSeconds(12 * 86_400)), .000001)
    }
    @Test fun `FSRS v6 uses official initial good stability`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val state = FsrsScheduler().review(LearningState("x", Skill.VOCAB_MEANING), Rating.GOOD, now)
        assertEquals(2.3065, state.stabilityDays, .000001)
        assertEquals(now.plusSeconds(2 * 86_400), state.dueAt)
    }
    @Test fun `session gives due questions priority`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val items = (1..30).map { LearningItem("c$it", 1, LearningItem.Kind.CHARACTER) }
        val states = items.take(20).map { LearningState(it.id, Skill.CHARACTER_WRITING, 2.0, dueAt = now.minusSeconds(1), lastReviewAt = now.minusSeconds(200_000)) }
        val plan = SessionComposer().compose(items, states, 15, now)
        assertTrue(plan.questions.count { it.origin == SelectionOrigin.DUE } >= plan.questions.count { it.origin == SelectionOrigin.NEW })
    }
    @Test fun `word waits until component is recognized`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val word = LearningItem("v-nihao", 1, LearningItem.Kind.VOCABULARY, listOf("c-ni", "c-hao"))
        assertTrue(SessionComposer().compose(listOf(word), emptyList(), 15, now).questions.isEmpty())
    }
    @Test fun `repeated recent failures make an item difficult`() {
        val now = Instant.parse("2026-01-01T00:00:00Z"); val item = LearningItem("c", 1, LearningItem.Kind.CHARACTER)
        val state = LearningState("c", Skill.CHARACTER_WRITING, 100.0, dueAt = now.plusSeconds(86_400), lastReviewAt = now)
        val plan = SessionComposer().compose(listOf(item), listOf(state), 15, now, mapOf(("c" to Skill.CHARACTER_WRITING) to 2))
        assertEquals(SelectionOrigin.DIFFICULT, plan.questions.first { it.skill == Skill.CHARACTER_WRITING }.origin)
    }
    @Test fun `character recall session schedules writing without recognition duplication`() {
        val now = Instant.parse("2026-01-01T00:00:00Z"); val item = LearningItem("c", 1, LearningItem.Kind.CHARACTER)
        val states = listOf(
            LearningState("c", Skill.CHARACTER_RECOGNITION, 100.0, dueAt = now.plusSeconds(86_400), lastReviewAt = now),
            LearningState("c", Skill.CHARACTER_WRITING, 2.0, dueAt = now.minusSeconds(1), lastReviewAt = now.minusSeconds(172_800))
        )
        val questions = SessionComposer().compose(listOf(item), states, 15, now).questions
        assertTrue(questions.any { it.skill == Skill.CHARACTER_WRITING && it.origin == SelectionOrigin.DUE })
        assertFalse(questions.any { it.skill == Skill.CHARACTER_RECOGNITION && it.origin == SelectionOrigin.DUE })
    }
    @Test fun `stroke detects reverse direction and count`() {
        val expected = listOf(listOf(Point(0f, 0f), Point(1f, 0f)))
        assertEquals(StrokeResult.Error.DIRECTION, StrokeMatcher().validate(expected, listOf(listOf(Point(1f, 0f), Point(0f, 0f)))).error)
        assertEquals(StrokeResult.Error.COUNT, StrokeMatcher().validate(expected, emptyList()).error)
    }
    @Test fun `stroke accepts scaled screen independent tolerance and detects order`() {
        val horizontal = listOf(Point(.1f, .2f), Point(.9f, .2f)); val vertical = listOf(Point(.5f, .3f), Point(.5f, .9f))
        val expected = listOf(horizontal, vertical)
        val tolerant = listOf(listOf(Point(.11f, .21f), Point(.88f, .19f)), listOf(Point(.49f, .31f), Point(.51f, .89f)))
        assertTrue(StrokeMatcher().validate(expected, tolerant).accepted)
        assertEquals(StrokeResult.Error.ORDER, StrokeMatcher().validate(expected, listOf(vertical, horizontal)).error)
    }
}
