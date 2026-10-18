package fr.hanzicoach.ui.triage

import fr.hanzicoach.data.DirectTransactor
import fr.hanzicoach.data.FakeCatalogDao
import fr.hanzicoach.data.FakeProgressDao
import fr.hanzicoach.data.FakeSettingsRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.data.catalog.CharacterEntity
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
class TriageViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun character(n: Int, level: Int = 1) = CharacterEntity(
        id = "char-$n", glyph = "字$n", level = level, writeLevel = level, pinyin = "zi$n",
        meanings = "sens $n", strokeCount = 5, radical = null, decomposition = null, introOrder = n
    )

    private fun triage(catalog: FakeCatalogDao, progress: FakeProgressDao = FakeProgressDao()) =
        TriageViewModel(
            catalog,
            ReviewRecorder(progress, DirectTransactor),
            FakeSettingsRepository(UserSettings(goalLevel = 2))
        )

    /** On marque le HSK 1, on passe au HSK 2, on termine : les deux niveaux sont déclarés. */
    @Test
    fun `marks made on another level tab are declared too`() = runTest(dispatcher) {
        val catalog = FakeCatalogDao(characters = listOf(character(1), character(2), character(3, level = 2)))
        val progress = FakeProgressDao()
        val viewModel = triage(catalog, progress)
        advanceUntilIdle()
        viewModel.cycle("char-1")
        viewModel.cycle("char-2")
        viewModel.selectLevel(2)
        advanceUntilIdle()
        viewModel.cycle("char-3")

        viewModel.finish {}
        advanceUntilIdle()

        assertEquals(
            setOf("char-1", "char-2", "char-3"),
            progress.activeClaimsOnce().map { it.charId }.toSet()
        )
    }

    /** « Reprendre le triage » retrouve la même instance : elle doit être de nouveau utilisable. */
    @Test
    fun `a finished triage can be taken again`() = runTest(dispatcher) {
        val viewModel = triage(FakeCatalogDao(characters = listOf(character(1))))
        advanceUntilIdle()
        viewModel.cycle("char-1")
        var done = false

        viewModel.finish { done = true }
        advanceUntilIdle()

        assertTrue(done)
        assertFalse(viewModel.state.value.saving)
        assertEquals(0, viewModel.state.value.recognisedCount)
    }
}
