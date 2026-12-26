package fr.hanzicoach.ui.characters

import fr.hanzicoach.data.FakeCatalogDao
import fr.hanzicoach.data.FakeProgressDao
import fr.hanzicoach.data.FakeSettingsRepository
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.ui.ItemStage
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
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
import org.junit.Assert.assertNotNull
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

    private val word = VocabularyEntity(
        id = "vocab-1", hanzi = "字1字2", level = 1, pinyin = "zìzì", meanings = "mot", glossable = true
    )

    private fun viewModel(catalog: FakeCatalogDao) = CharacterSheetViewModel(
        catalog, FakeProgressDao(), FakeSettingsRepository(UserSettings(goalLevel = 2))
    )

    private fun catalogWithWord() = FakeCatalogDao(
        characters = listOf(character(1), character(2)),
        vocabulary = listOf(word),
        links = listOf(CharacterWordEntity("char-1", "vocab-1", 0), CharacterWordEntity("char-2", "vocab-1", 1))
    )

    @Test
    fun `opening another character does not show the previous one meanwhile`() = runTest(dispatcher) {
        val viewModel = viewModel(FakeCatalogDao(characters = listOf(character(1), character(2))))

        viewModel.load("char-1")
        advanceUntilIdle()
        viewModel.load("char-2")

        assertTrue(viewModel.state.value.loading)
        assertNull(viewModel.state.value.itemId)
        advanceUntilIdle()
        assertEquals("char-2", viewModel.state.value.itemId)
        assertEquals("字2", viewModel.state.value.hanzi)
    }

    @Test
    fun `a character sheet lists its words and its skills`() = runTest(dispatcher) {
        val viewModel = viewModel(catalogWithWord())

        viewModel.load("char-1")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.isWord)
        assertEquals(listOf("vocab-1"), state.links.map { it.id })
        assertNotNull(state.skills)
        assertEquals(ItemStage.NEW, state.stage)
        assertEquals("à apprendre", state.due)
    }

    @Test
    fun `a word sheet lists its characters in order, without skills`() = runTest(dispatcher) {
        val viewModel = viewModel(catalogWithWord())

        viewModel.load("vocab-1")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertTrue(state.isWord)
        assertEquals("字1字2", state.hanzi)
        assertEquals(listOf("char-1", "char-2"), state.links.map { it.id })
        assertEquals(listOf("字1", "字2"), state.links.map { it.hanzi })
        assertNull(state.skills)
    }

    @Test
    fun `an unknown id ends the loading with an empty sheet`() = runTest(dispatcher) {
        val viewModel = viewModel(catalogWithWord())

        viewModel.load("inconnu")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.loading)
        assertEquals("inconnu", state.itemId)
        assertEquals("", state.hanzi)
    }

    @Test
    fun `decomposition keeps each known component once`() {
        assertEquals(listOf("亻", "也"), decompositionParts("他", "⿰亻也"))
        assertEquals(listOf("一"), decompositionParts("万", "⿱一？"))
        assertEquals(listOf("木"), decompositionParts("林", "⿰木木"))
        assertEquals(emptyList<String>(), decompositionParts("口", "口"))
        assertEquals(emptyList<String>(), decompositionParts("口", null))
    }

    private val now = Instant.parse("2026-12-26T12:00:00Z")

    private fun dueIn(duration: Duration, lapses: Int = 0) = listOf(
        MasteryRow(
            itemId = "char-1", skill = Skill.RECOGNITION.name, stabilityDays = 4.0,
            lapses = lapses, dueEpochMillis = now.plus(duration).toEpochMilli()
        )
    )

    @Test
    fun `due text counts study days`() {
        val utc = ZoneOffset.UTC
        assertEquals("à apprendre", dueText(emptyList(), Skill.RECOGNITION, now, utc))
        // 2 h du matin le lendemain : encore la même journée d'étude, qui finit à 4 h.
        assertEquals("↻ aujourd'hui", dueText(dueIn(Duration.ofHours(14)), Skill.RECOGNITION, now, utc))
        assertEquals("↻ demain", dueText(dueIn(Duration.ofDays(1)), Skill.RECOGNITION, now, utc))
        assertEquals("↻ 5 jours", dueText(dueIn(Duration.ofDays(5)), Skill.RECOGNITION, now, utc))
        assertEquals("↻ 3 semaines", dueText(dueIn(Duration.ofDays(21)), Skill.RECOGNITION, now, utc))
        assertEquals("↻ 3 mois", dueText(dueIn(Duration.ofDays(90)), Skill.RECOGNITION, now, utc))
        assertEquals("↻ demain · raté 1×", dueText(dueIn(Duration.ofDays(1), lapses = 1), Skill.RECOGNITION, now, utc))
    }
}
