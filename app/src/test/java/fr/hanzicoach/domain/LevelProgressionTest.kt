package fr.hanzicoach.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelProgressionTest {

    /**
     * Un niveau à l'ancienne : tout se trace. C'est le HSK 3 et au-delà, où les 150 caractères
     * demandés à l'écrit sont pris dans la liste de lecture du même niveau — et c'était,
     * jusqu'ici, la façon dont l'application traitait tous les niveaux.
     */
    private fun written(level: Int, validated: Int, total: Int, words: Int = 0, totalWords: Int = 0) =
        LevelStatus(
            level = level, written = validated, toWrite = total, read = 0, toRead = 0,
            validatedWords = words, totalWords = totalWords
        )

    @Test
    fun `a level with characters left to validate does not open the next one`() {
        assertEquals(1, LevelProgression.next(written(1, validated = 245, total = 246)))
    }

    @Test
    fun `a fully validated level opens the next one`() {
        assertEquals(2, LevelProgression.next(written(1, validated = 246, total = 246)))
    }

    /**
     * Le cas du HSK 1 tel que le standard le définit : aucun caractère à tracer, 246 à reconnaître.
     * Une exigence vide ne doit pas bloquer le niveau — sans quoi il ne se franchirait jamais —,
     * mais elle ne doit pas non plus le déclarer acquis à elle seule.
     */
    @Test
    fun `a level that demands no handwriting is validated on reading alone`() {
        val status = LevelStatus(level = 1, written = 0, toWrite = 0, read = 246, toRead = 246)
        assertTrue(status.isComplete)
        assertEquals(2, LevelProgression.next(status))
    }

    @Test
    fun `reading everything is not enough while a character is still owed in writing`() {
        val status = LevelStatus(level = 1, written = 94, toWrite = 95, read = 151, toRead = 151)
        assertFalse(status.isComplete)
        assertEquals(1, LevelProgression.next(status))
    }

    @Test
    fun `writing everything is not enough while a character is still owed in reading`() {
        val status = LevelStatus(level = 1, written = 95, toWrite = 95, read = 150, toRead = 151)
        assertFalse(status.isComplete)
    }

    @Test
    fun `a level whose vocabulary is unfinished does not open the next one`() {
        // Un niveau, c'est des caractères et un vocabulaire : savoir tracer 电 et 脑 ne dit pas
        // qu'« ordinateur » s'écrit 电脑.
        val status = written(1, validated = 246, total = 246, words = 100, totalWords = 153)
        assertFalse(status.isComplete)
        assertEquals(1, LevelProgression.next(status))
    }

    @Test
    fun `a level opens the next one once both halves are validated`() {
        val status = written(1, validated = 246, total = 246, words = 153, totalWords = 153)
        assertTrue(status.isComplete)
        assertEquals(2, LevelProgression.next(status))
    }

    @Test
    fun `a validated vocabulary is not enough on its own`() {
        assertFalse(written(1, validated = 200, total = 246, words = 153, totalWords = 153).isComplete)
    }

    @Test
    fun `the progress ratio counts every half of the level`() {
        val status = LevelStatus(
            level = 1, written = 50, toWrite = 95, read = 73, toRead = 151,
            validatedWords = 0, totalWords = 154
        )
        assertEquals(.3075f, status.ratio, 1e-4f)
    }

    @Test
    fun `the last level has no successor`() {
        val status = written(LevelProgression.LAST_LEVEL, validated = 413, total = 413)
        assertEquals(LevelProgression.LAST_LEVEL, LevelProgression.next(status))
    }

    @Test
    fun `an empty level is never complete`() {
        // Un catalogue qui ne répondrait rien ferait autrement franchir tous les niveaux d'un coup.
        val empty = LevelStatus(level = 3, written = 0, toWrite = 0, read = 0, toRead = 0)
        assertFalse(empty.isComplete)
        assertEquals(3, LevelProgression.next(empty))
    }

    @Test
    fun `progress ratio stays within bounds`() {
        assertEquals(0f, written(1, 0, 0).ratio, 1e-6f)
        assertEquals(.5f, written(1, 123, 246).ratio, 1e-6f)
        assertEquals(1f, written(1, 300, 246).ratio, 1e-6f)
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
        val done = written(1, validated = 246, total = 246, words = 153, totalWords = 153)
        assertEquals(2, LevelProgression.next(done))
        assertEquals(1, LevelProgression.next(done, ceiling = 1))
        assertEquals(2, LevelProgression.next(done, ceiling = 3))
    }

    @Test
    fun `a ceiling beyond the last level does not open a seventh`() {
        val done = written(6, validated = 413, total = 413, words = 10, totalWords = 10)
        assertEquals(6, LevelProgression.next(done, ceiling = 99))
    }
}
