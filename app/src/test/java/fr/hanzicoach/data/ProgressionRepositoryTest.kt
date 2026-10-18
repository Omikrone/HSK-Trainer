package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Où en est l'apprentissage, et ce qu'il reste à faire.
 *
 * La distinction que ces tests tiennent avant tout est celle qui porte tout le calcul de charge :
 * un caractère **commencé** ne repassera pas par la découverte, mais n'a rien prouvé pour autant,
 * et n'est donc pas **validé**.
 */
class ProgressionRepositoryTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.of(2026, 4, 20)
    private val now: Instant = today.atTime(LocalTime.of(10, 0)).atZone(zone).toInstant()

    private fun startOfDay(day: LocalDate = today): Long =
        day.atStartOfDay(zone).toInstant().toEpochMilli()

    // --- Un petit catalogue -------------------------------------------------------------------

    /**
     * Un caractère. `writeLevel` nul = le standard ne le fait jamais tracer, il ne s'apprend et
     * ne se valide qu'en reconnaissance.
     */
    private fun char(
        n: Int,
        glyph: String = "字$n",
        level: Int = 1,
        writeLevel: Int? = 1,
        strokes: Int = 6
    ) = CharacterEntity(
        id = "char-$n", glyph = glyph, level = level, writeLevel = writeLevel,
        pinyin = "zi$n", meanings = "sens $n", strokeCount = strokes,
        radical = null, decomposition = null, introOrder = n
    )

    private fun word(n: Int, chars: List<Int>, level: Int = 1, glossable: Boolean = true) =
        VocabularyEntity(
            id = "vocab-$n", hanzi = chars.joinToString("") { "字$it" }, level = level,
            pinyin = "ci$n", meanings = "mot $n", glossable = glossable
        )

    private fun links(n: Int, chars: List<Int>) =
        chars.mapIndexed { position, c -> CharacterWordEntity("char-$c", "vocab-$n", position) }

    private fun state(
        id: String,
        skill: Skill,
        itemType: ItemType = ItemType.CHARACTER,
        stability: Double = 5.0,
        level: Int = 1,
        dueAt: Instant = now
    ) = LearningStateEntity(
        itemId = id, itemType = itemType.name, skill = skill.name, level = level,
        stabilityDays = stability, difficulty = 5.0, dueEpochMillis = dueAt.toEpochMilli(),
        lapses = 0, lastReviewEpochMillis = now.minusSeconds(86_400).toEpochMilli()
    )

    private fun event(
        id: String,
        skill: Skill,
        phase: Phase = Phase.REVIEW,
        itemType: ItemType = ItemType.CHARACTER,
        success: Boolean = true,
        at: Instant = now
    ) = ReviewEventEntity(
        itemId = id, itemType = itemType.name, skill = skill.name, phase = phase.name,
        rating = if (success) "GOOD" else "AGAIN", success = success, durationMillis = 1000,
        hintsUsed = 0, wrongStrokes = 0, reviewedAt = at.toEpochMilli()
    )

    private fun progression(
        catalog: FakeCatalogDao = FakeCatalogDao(),
        progress: FakeProgressDao = FakeProgressDao()
    ) = ProgressionRepository(catalog, progress)

    private fun settings(
        charPace: Int = 5,
        sessionMinutes: Int = 15,
        goalLevel: Int = 1,
        paceUpdatedEpochDay: Long = today.toEpochDay(),
        sentencesEnabled: Boolean = false
    ) = UserSettings(
        targetLevel = 1, sessionMinutes = sessionMinutes, charPace = charPace,
        goalLevel = goalLevel, paceUpdatedEpochDay = paceUpdatedEpochDay,
        sentencesEnabled = sentencesEnabled
    )

    // --- Rythme du vocabulaire et avancement -------------------------------------------------

    @Test
    fun `the word pace follows the shape of the level, not a fixed number`() = runTest {
        // Deux caractères, quatre mots à carte : deux mots par caractère introduit.
        val catalog = FakeCatalogDao(
            characters = listOf(char(1), char(2)),
            vocabulary = (1..4).map { word(it, listOf(1, 2)) },
            links = (1..4).flatMap { links(it, listOf(1, 2)) }
        )
        assertEquals(6, progression(catalog).wordsPerDay(level = 1, newCharsPerDay = 3, goalLevel = 1))
    }

    @Test
    fun `no new characters means no new words`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1)),
            vocabulary = listOf(word(1, listOf(1)))
        )
        assertEquals(0, progression(catalog).wordsPerDay(level = 1, newCharsPerDay = 0, goalLevel = 1))
    }

    @Test
    fun `the level status counts each half against what the standard demands`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = 1), char(2, writeLevel = null)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.WRITING, stability = 3.0),
                state("char-2", Skill.RECOGNITION, stability = 3.0)
            ),
            events = listOf(
                event("char-1", Skill.WRITING),
                event("char-2", Skill.RECOGNITION)
            )
        )

        val status = progression(catalog, progress).levelStatus(level = 1, goalLevel = 1)

        assertEquals(1, status.toWrite)
        assertEquals(1, status.written)
        assertEquals(1, status.toRead)
        assertEquals(1, status.read)
        assertEquals(1, status.totalWords)
        assertEquals(0, status.validatedWords)
    }

    @Test
    fun `a state seeded by triage is started but not validated`() = runTest {
        // La distinction porte tout le calcul de charge : ce qui est commencé ne repassera pas par
        // la découverte, mais n'a rien prouvé pour autant.
        val catalog = FakeCatalogDao(characters = listOf(char(1, writeLevel = 1)))
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING, stability = 3.0)))
        val repository = progression(catalog, progress)

        assertEquals(0, repository.levelStatus(level = 1, goalLevel = 1).written)
        assertEquals(0, repository.goalWorkload(goalLevel = 1).toDiscoverWritten)
    }

    /**
     * Le HSK 6 compte plus de mille mots à reconnaître : une seule requête `IN (…)` dépassait les
     * 999 variables que SQLite accepte jusqu'à Android 11, et l'application plantait.
     */
    @Test
    fun `no count binds more variables than SQLite accepts`() = runTest {
        val chars = (1..20).map { char(it, level = 6, writeLevel = null) }
        val pairs = (1..1200).associateWith { listOf(it % 20 + 1, (it + 1) % 20 + 1) }
        val catalog = FakeCatalogDao(
            characters = chars,
            vocabulary = pairs.map { (n, c) -> word(n, c, level = 6) },
            links = pairs.flatMap { (n, c) -> links(n, c) }
        )
        val fake = FakeProgressDao()
        var widest = 0
        val bounded = object : ProgressDao by fake {
            override suspend fun countValidatedIn(ids: List<String>, skills: List<String>, minStability: Double): Int {
                widest = maxOf(widest, ids.size + skills.size + 1)
                return fake.countValidatedIn(ids, skills, minStability)
            }

            override suspend fun countStartedIn(ids: List<String>, skills: List<String>): Int {
                widest = maxOf(widest, ids.size + skills.size)
                return fake.countStartedIn(ids, skills)
            }
        }
        val workload = ProgressionRepository(catalog, bounded).goalWorkload(6)
        assertTrue("variables d'une seule requête : $widest", widest <= 999)
        assertEquals(1200, workload.remainingWords)
    }
}
