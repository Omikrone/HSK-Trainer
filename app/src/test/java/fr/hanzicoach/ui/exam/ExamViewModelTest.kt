package fr.hanzicoach.ui.exam

import fr.hanzicoach.data.ExamRepository
import fr.hanzicoach.data.FakeCatalogDao
import fr.hanzicoach.data.FakeProgressDao
import fr.hanzicoach.data.FakeSettingsRepository
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.data.catalog.SentenceEntity
import fr.hanzicoach.data.catalog.SentenceItemEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExamViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Assez de phrases disjointes pour composer une copie entière. */
    private fun catalog(size: Int = 120): FakeCatalogDao {
        val words = (0 until size).map { "${'一' + it}${'宀' + it}" }
        return FakeCatalogDao(
            vocabulary = words.mapIndexed { i, w -> VocabularyEntity("vocab-$i", w, 1, "ci", "mot $i", true) },
            sentences = words.mapIndexed { i, w -> SentenceEntity("s-$i", "我${w}吗", "traduction $i", 1, "vocab-$i", 1, 2) },
            sentenceItems = (0 until size).map { SentenceItemEntity("s-$it", "item-$it", 0) }
        )
    }

    private fun exam(catalog: FakeCatalogDao, progress: FakeProgressDao) = ExamViewModel(
        ExamRepository(catalog, progress, dispatcher),
        ProgressionRepository(catalog, progress),
        FakeSettingsRepository(UserSettings(goalLevel = 1))
    )

    /** « Rien ne sera enregistré », promet le dialogue : le chronomètre ne doit pas rendre la copie. */
    @Test
    fun `an abandoned paper is never recorded`() = runTest(dispatcher) {
        val progress = FakeProgressDao()
        val viewModel = exam(catalog(), progress)
        viewModel.start(1, runId = 1)
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        assertFalse(viewModel.state.value.paper!!.isEmpty)

        viewModel.abandon()
        advanceUntilIdle()

        assertEquals(0, progress.examResults().size)
    }

    @Test
    fun `a paper abandoned while it is being composed never starts its clock`() = runTest(dispatcher) {
        val progress = FakeProgressDao()
        val viewModel = exam(catalog(), progress)
        viewModel.start(1, runId = 1)

        viewModel.abandon()
        advanceUntilIdle()

        assertEquals(0, progress.examResults().size)
    }
}
