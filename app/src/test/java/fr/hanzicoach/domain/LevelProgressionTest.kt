package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelProgressionTest {

    @Test
    fun `a level with characters left to validate does not open the next one`() {
        assertEquals(1, LevelProgression.next(LevelStatus(level = 1, validated = 245, total = 246)))
    }

    @Test
    fun `a fully validated level opens the next one`() {
        assertEquals(2, LevelProgression.next(LevelStatus(level = 1, validated = 246, total = 246)))
    }

    @Test
    fun `the last level has no successor`() {
        val status = LevelStatus(level = LevelProgression.LAST_LEVEL, validated = 413, total = 413)
        assertEquals(LevelProgression.LAST_LEVEL, LevelProgression.next(status))
    }

    @Test
    fun `an empty level is never complete`() {
        // Un catalogue qui ne répondrait rien ferait autrement franchir tous les niveaux d'un coup.
        assertFalse(LevelStatus(level = 3, validated = 0, total = 0).isComplete)
        assertEquals(3, LevelProgression.next(LevelStatus(level = 3, validated = 0, total = 0)))
    }

    @Test
    fun `progress ratio stays within bounds`() {
        assertEquals(0f, LevelStatus(1, 0, 0).ratio, 1e-6f)
        assertEquals(.5f, LevelStatus(1, 123, 246).ratio, 1e-6f)
        assertEquals(1f, LevelStatus(1, 300, 246).ratio, 1e-6f)
    }

    @Test
    fun `the validated threshold separates a first failure from a first success`() {
        val scheduler = FsrsScheduler()
        val fresh = LearningState("char-4e00", Skill.WRITING)
        val now = java.time.Instant.parse("2027-03-01T08:00:00Z")
        val failed = scheduler.review(fresh, Rating.AGAIN, now)
        val passed = scheduler.review(fresh, Rating.HARD, now)
        assertTrue(failed.stabilityDays < LearningState.VALIDATED_STABILITY_DAYS)
        assertTrue(passed.stabilityDays >= LearningState.VALIDATED_STABILITY_DAYS)
    }
}
