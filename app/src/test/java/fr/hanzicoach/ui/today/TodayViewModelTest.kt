package fr.hanzicoach.ui.today

import fr.hanzicoach.data.DirectTransactor
import fr.hanzicoach.data.FakeCatalogDao
import fr.hanzicoach.data.FakeProgressDao
import fr.hanzicoach.data.FakeSettingsRepository
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterGraphicsEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.ui.session.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /**
     * La dernière carte prévue est ratée, et l'on quitte sur la correction : la journée doit encore
     * son rattrapage. L'accueil ne voyait que nouveautés, révisions et vérifications, et annonçait
     * la séance terminée, sans bouton pour la reprendre.
     */
    @Test
    fun `a day left with only its recovery still offers to resume`() = runTest(dispatcher) {
        val catalog = FakeCatalogDao(
            characters = listOf(
                CharacterEntity(
                    id = "char-1", glyph = "字", level = 1, writeLevel = 1, pinyin = "zi",
                    meanings = "sens", strokeCount = 5, radical = null, decomposition = null, introOrder = 1
                )
            ),
            graphics = listOf(CharacterGraphicsEntity("char-1", "[]", "[]"))
        )
        val progress = FakeProgressDao(
            states = listOf(
                LearningStateEntity(
                    itemId = "char-1", itemType = ItemType.CHARACTER.name, skill = Skill.WRITING.name,
                    level = 1, stabilityDays = 5.0, difficulty = 5.0, dueEpochMillis = 0L,
                    lapses = 0, lastReviewEpochMillis = null
                )
            )
        )
        val settings = FakeSettingsRepository(UserSettings(charPace = 1, sentencesEnabled = false, goalLevel = 1))
        val progression = ProgressionRepository(catalog, progress)
        fun learning() = LearningRepository(catalog, progress, settings, progression, dispatcher)
        val recorder = ReviewRecorder(progress, DirectTransactor)

        val session = SessionViewModel(catalog, learning(), recorder, settings)
        session.start(0)
        advanceUntilIdle()
        session.judge(Rating.AGAIN, failedChecks = 3, hintsUsed = 0)
        advanceUntilIdle()
        val reopened = SessionViewModel(catalog, learning(), recorder, settings)
        reopened.start(0)
        advanceUntilIdle()
        assertEquals(listOf(Phase.RECOVERY), reopened.state.value.plan.cards.map { it.phase })

        val today = TodayViewModel(learning(), recorder, settings, progress, catalog)
        advanceUntilIdle()

        assertTrue(today.state.value.hasWork)
        assertFalse(today.state.value.doneForToday)
    }

    /**
     * La nouveauté est découverte, et l'on quitte avant son « Retrouver » : la journée le doit
     * encore. L'accueil le compte parmi les nouveautés, une seule fois, et propose de reprendre.
     */
    @Test
    fun `a day left with only its Retrouver still offers to resume`() = runTest(dispatcher) {
        val catalog = FakeCatalogDao(
            characters = listOf(
                CharacterEntity(
                    id = "char-1", glyph = "字", level = 1, writeLevel = 1, pinyin = "zi",
                    meanings = "sens", strokeCount = 5, radical = null, decomposition = null, introOrder = 1
                )
            ),
            graphics = listOf(CharacterGraphicsEntity("char-1", "[]", "[]"))
        )
        val progress = FakeProgressDao()
        val settings = FakeSettingsRepository(UserSettings(charPace = 1, sentencesEnabled = false, goalLevel = 1))
        val progression = ProgressionRepository(catalog, progress)
        fun learning() = LearningRepository(catalog, progress, settings, progression, dispatcher)
        val recorder = ReviewRecorder(progress, DirectTransactor)

        val session = SessionViewModel(catalog, learning(), recorder, settings)
        session.start(0)
        advanceUntilIdle()
        assertEquals(listOf(Phase.DISCOVERY, Phase.RECALL), session.state.value.plan.cards.map { it.phase })
        session.judge(Rating.GOOD, failedChecks = 0, hintsUsed = 0)
        advanceUntilIdle()
        val reopened = SessionViewModel(catalog, learning(), recorder, settings)
        reopened.start(0)
        advanceUntilIdle()
        assertEquals(listOf(Phase.RECALL), reopened.state.value.plan.cards.map { it.phase })

        val today = TodayViewModel(learning(), recorder, settings, progress, catalog)
        advanceUntilIdle()

        assertEquals(1, today.state.value.newCount)
        assertTrue(today.state.value.hasWork)
        assertFalse(today.state.value.doneForToday)
    }
}
