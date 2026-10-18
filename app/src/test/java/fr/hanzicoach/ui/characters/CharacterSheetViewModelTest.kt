package fr.hanzicoach.ui.characters

import fr.hanzicoach.data.DirectTransactor
import fr.hanzicoach.data.FakeCatalogDao
import fr.hanzicoach.data.FakeProgressDao
import fr.hanzicoach.data.ReviewRecorder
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CharacterSheetViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun character(n: Int) = CharacterEntity(
        id = "char-$n", glyph = "字$n", level = 1, writeLevel = 1, pinyin = "zi$n",
        meanings = "sens $n", strokeCount = 5, radical = null, decomposition = null, introOrder = n
    )

    /** La fiche d'un autre caractère ne montre pas la précédente le temps de se charger. */
    @Test
    fun `opening another character does not show the previous one meanwhile`() = runTest(dispatcher) {
        val catalog = FakeCatalogDao(characters = listOf(character(1), character(2)))
        val progress = FakeProgressDao()
        val viewModel = CharacterSheetViewModel(catalog, progress, ReviewRecorder(progress, DirectTransactor))
        viewModel.load("char-1")
        advanceUntilIdle()

        viewModel.load("char-2")

        assertTrue(viewModel.state.value.loading)
        assertNull(viewModel.state.value.detail)
        advanceUntilIdle()
        assertEquals("char-2", viewModel.state.value.detail?.id)
    }
}
