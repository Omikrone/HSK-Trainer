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
    fun `a level whose vocabulary is unfinished does not open the next one`() {
        // Un niveau, c'est des caractères et un vocabulaire : savoir tracer 电 et 脑 ne dit pas
        // qu'« ordinateur » s'écrit 电脑.
        val status = LevelStatus(
            level = 1, validated = 246, total = 246, validatedWords = 100, totalWords = 153
        )
        assertFalse(status.isComplete)
        assertEquals(1, LevelProgression.next(status))
    }

    @Test
    fun `a level opens the next one once both halves are validated`() {
        val status = LevelStatus(
            level = 1, validated = 246, total = 246, validatedWords = 153, totalWords = 153
        )
        assertTrue(status.isComplete)
        assertEquals(2, LevelProgression.next(status))
    }

    @Test
    fun `a validated vocabulary is not enough on its own`() {
        val status = LevelStatus(
            level = 1, validated = 200, total = 246, validatedWords = 153, totalWords = 153
        )
        assertFalse(status.isComplete)
    }

    @Test
    fun `the progress ratio counts both halves of the level`() {
        val status = LevelStatus(
            level = 1, validated = 123, total = 246, validatedWords = 0, totalWords = 154
        )
        assertEquals(.3075f, status.ratio, 1e-4f)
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

    @Test
    fun `the goal level caps the progression`() {
        // Un HSK 1 terminé ouvre le HSK 2 — sauf si le HSK 1 était justement l'objectif : le
        // niveau doit alors rester en place pour que le HSK blanc ait quelque chose à constater.
        val done = LevelStatus(level = 1, validated = 246, total = 246, validatedWords = 153, totalWords = 153)
        assertEquals(2, LevelProgression.next(done))
        assertEquals(1, LevelProgression.next(done, ceiling = 1))
        assertEquals(2, LevelProgression.next(done, ceiling = 3))
    }

    @Test
    fun `a ceiling beyond the last level does not open a seventh`() {
        val done = LevelStatus(level = 6, validated = 413, total = 413, validatedWords = 10, totalWords = 10)
        assertEquals(6, LevelProgression.next(done, ceiling = 99))
    }
}
