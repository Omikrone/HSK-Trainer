package fr.hanzicoach.ui.session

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

/**
 * La machine à états de la séance.
 *
 * C'est là que vivent les règles qui ne se voient qu'à l'usage, et dont les commentaires du code
 * disent qu'elles ont déjà été prises de travers une fois : une carte enregistrée dès qu'elle est
 * jugée et pas quand on appuie sur « Continuer », un rang qui garantit qu'elle ne compte qu'une
 * fois, une carte ratée remise en file **avant** que l'écriture en base soit finie, et une
 * échéance qui ne doit pas se coller à la carte suivante quand deux écritures se chevauchent.
 *
 * Aucune n'était testée : elles vivaient dans un ViewModel qu'aucun test ne savait construire.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)
    @After fun reset() = Dispatchers.resetMain()

    // --- Un catalogue minimal, mais complet ------------------------------------------------------

    private fun character(n: Int) = CharacterEntity(
        id = "char-$n", glyph = "字$n", level = 1, writeLevel = 1, pinyin = "zi$n",
        meanings = "sens $n", strokeCount = 5, radical = null, decomposition = null, introOrder = n
    )

    private fun graphics(n: Int) = CharacterGraphicsEntity("char-$n", "[]", "[]")

    private fun dueState(n: Int) = LearningStateEntity(
        itemId = "char-$n", itemType = ItemType.CHARACTER.name, skill = Skill.WRITING.name,
        level = 1, stabilityDays = 5.0, difficulty = 5.0, dueEpochMillis = 0L,
        lapses = 0, lastReviewEpochMillis = null
    )

    private fun viewModel(
        count: Int = 3,
        withGraphics: Set<Int> = (1..count).toSet(),
        mode: SessionMode = SessionMode.DAILY,
        progress: FakeProgressDao = FakeProgressDao(states = (1..count).map { dueState(it) }),
        /** Des caractères de plus, rangés après les autres : ils ne servent que de voisins. */
        extra: List<CharacterEntity> = emptyList()
    ): Pair<SessionViewModel, FakeProgressDao> {
        val catalog = FakeCatalogDao(
            characters = (1..count).map { character(it) } + extra,
            graphics = withGraphics.map { graphics(it) }
        )
        val settings = FakeSettingsRepository(
            // Une nouveauté par jour au plus. Avec les états par défaut, tous les caractères sont
            // déjà couverts : la séance ne contient que les révisions qu'on lui donne. Sans état,
            // elle découvre le premier caractère, et lui seul.
            UserSettings(charPace = 1, sentencesEnabled = false, goalLevel = 1)
        )
        val progression = ProgressionRepository(catalog, progress)
        return SessionViewModel(
            catalog = catalog,
            learning = LearningRepository(catalog, progress, settings, progression, dispatcher),
            recorder = ReviewRecorder(progress, DirectTransactor),
            settingsRepository = settings,
            mode = mode
        ) to progress
    }

    // --- Composer, et ne recomposer qu'à bon escient ---------------------------------------------

    @Test
    fun `a session opens on its first card`() = runTest(dispatcher) {
        val (vm, _) = viewModel()
        vm.start(runId = 0)
        advanceUntilIdle()

        assertFalse(vm.state.value.loading)
        assertEquals(3, vm.state.value.plan.cards.size)
        assertNotNull(vm.state.value.loaded)
        assertEquals(3, vm.state.value.remaining)
    }

    @Test
    fun `coming back to the same run resumes rather than recomposes`() = runTest(dispatcher) {
        // Une rotation de l'écran redemande le même lancement : la séance doit reprendre où elle
        // en était, plan et compteurs compris.
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, failedChecks = 0, hintsUsed = 0)
        vm.next(); advanceUntilIdle()
        assertEquals(1, vm.state.value.index)

        vm.start(0); advanceUntilIdle()
        assertEquals(1, vm.state.value.index)
    }

    @Test
    fun `a new run composes a fresh session`() = runTest(dispatcher) {
        // Sans cela, la deuxième séance de la journée rouvrait la première, son plan épuisé et
        // son résumé déjà affiché.
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, 0, 0)
        vm.next(); advanceUntilIdle()

        vm.start(1); advanceUntilIdle()
        assertEquals(0, vm.state.value.index)
        assertEquals(0, vm.state.value.answered)
    }

    // --- Ce qu'un jugement écrit, et quand -------------------------------------------------------

    @Test
    fun `judging records the card at once, without waiting for Continue`() = runTest(dispatcher) {
        // Quitter la séance sur une correction affichée effaçait sinon le travail qu'on venait de
        // faire, et l'application reproposait la carte le lendemain.
        val (vm, progress) = viewModel()
        vm.start(0); advanceUntilIdle()

        vm.judge(Rating.GOOD, 0, 0)
        advanceUntilIdle()

        assertEquals(1, progress.listEvents().size)
        assertTrue(vm.state.value.judged)
    }

    @Test
    fun `two taps on Continue move on by one card only`() = runTest(dispatcher) {
        // Sans garde, la carte d'après était sautée : ni montrée ni enregistrée.
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, 0, 0); advanceUntilIdle()

        vm.next(); vm.next(); advanceUntilIdle()

        assertEquals(1, vm.state.value.index)
    }

    @Test
    fun `a card judged twice is only recorded once`() = runTest(dispatcher) {
        // La conclusion se recompose : le garde sur le rang est tout ce qui l'empêche d'écrire
        // à chaque passage.
        val (vm, progress) = viewModel()
        vm.start(0); advanceUntilIdle()

        vm.judge(Rating.GOOD, 0, 0)
        vm.judge(Rating.GOOD, 0, 0)
        vm.judge(Rating.AGAIN, 1, 0)
        advanceUntilIdle()

        assertEquals(1, progress.listEvents().size)
        assertEquals(1, vm.state.value.answered)
    }

    @Test
    fun `a judged card stops being counted as remaining while its correction is read`() = runTest(dispatcher) {
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        assertEquals(3, vm.state.value.remaining)

        vm.judge(Rating.GOOD, 0, 0)
        assertEquals(2, vm.state.value.remaining)
    }

    @Test
    fun `a failed card is queued again immediately`() = runTest(dispatcher) {
        // La remise en file se fait dans l'état, sans attendre l'écriture : le compte de cartes
        // restantes doit être juste pendant qu'on lit la correction. Trois cartes seulement : la
        // carte ratée revient en dernier, faute de cartes pour s'intercaler.
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()

        vm.judge(Rating.AGAIN, failedChecks = 3, hintsUsed = 0)

        assertEquals(4, vm.state.value.plan.cards.size)
        assertEquals(Phase.RECOVERY, vm.state.value.plan.cards.last().phase)
        assertEquals(0, vm.state.value.correct)
        assertEquals(1, vm.state.value.answered)
    }

    @Test
    fun `the due date announced is the one that was written`() = runTest(dispatcher) {
        val (vm, progress) = viewModel()
        vm.start(0); advanceUntilIdle()
        val id = vm.state.value.loaded!!.card.itemId

        vm.judge(Rating.GOOD, 0, 0)
        advanceUntilIdle()

        val written = progress.listStates()
            .single { it.itemId == id && it.skill == Skill.WRITING.name }
        assertEquals(written.dueEpochMillis, vm.state.value.nextDueAt!!.toEpochMilli())
    }

    @Test
    fun `moving on drops the previous card's due date`() = runTest(dispatcher) {
        // L'échéance de la carte précédente n'a rien à faire sous celle-ci le temps que
        // l'écriture rende la sienne.
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, 0, 0); advanceUntilIdle()
        assertNotNull(vm.state.value.nextDueAt)

        vm.next(); advanceUntilIdle()
        assertNull(vm.state.value.nextDueAt)
        assertFalse(vm.state.value.judged)
        // Et la carte suivante est bien celle qu'on attend, pas la précédente relue.
        assertEquals(1, vm.state.value.index)
    }

    // --- Le catalogue qui ne suit pas -------------------------------------------------------------

    @Test
    fun `a card the catalogue cannot draw is skipped, not a dead end`() = runTest(dispatcher) {
        // Sans graphisme, la carte ne peut pas être corrigée : on la saute plutôt que de bloquer
        // la séance sur un écran vide.
        val (vm, _) = viewModel(count = 3, withGraphics = setOf(2, 3))
        vm.start(0); advanceUntilIdle()

        assertNotNull(vm.state.value.loaded)
        assertEquals(1, vm.state.value.index)
    }

    @Test
    fun `a session where nothing can be drawn ends instead of hanging`() = runTest(dispatcher) {
        val (vm, _) = viewModel(count = 3, withGraphics = emptySet())
        vm.start(0); advanceUntilIdle()

        assertTrue(vm.state.value.finished)
        assertNull(vm.state.value.loaded)
    }

    // --- Révision libre ---------------------------------------------------------------------------

    @Test
    fun `free review journals its cards and schedules nothing`() = runTest(dispatcher) {
        val (vm, progress) = viewModel(mode = SessionMode.PRACTICE)
        vm.start(0); advanceUntilIdle()
        val before = progress.listStates().map { it.dueEpochMillis }

        vm.judge(Rating.AGAIN, 2, 0)
        advanceUntilIdle()

        assertEquals(Phase.PRACTICE.name, progress.listEvents().single().phase)
        assertEquals(before, progress.listStates().map { it.dueEpochMillis })
        // Rien n'est replanifié : il n'y a donc aucune échéance à annoncer.
        assertNull(vm.state.value.nextDueAt)
    }

    @Test
    fun `free review has no block to announce`() = runTest(dispatcher) {
        val (vm, _) = viewModel(mode = SessionMode.PRACTICE)
        vm.start(0); advanceUntilIdle()
        assertNull(vm.state.value.block)
    }

    // --- La note déduite --------------------------------------------------------------------------

    @Test
    fun `a card retrieved without a slip is good`() = runTest(dispatcher) {
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        assertEquals(Rating.GOOD, vm.deducedRating(failedChecks = 0, hintsUsed = 0, revealed = false))
    }

    @Test
    fun `revealing the answer is always again`() = runTest(dispatcher) {
        val (vm, _) = viewModel()
        vm.start(0); advanceUntilIdle()
        assertEquals(Rating.AGAIN, vm.deducedRating(failedChecks = 0, hintsUsed = 0, revealed = true))
    }

    @Test
    fun `the session ends once its last card is answered`() = runTest(dispatcher) {
        val (vm, _) = viewModel(count = 1)
        vm.start(0); advanceUntilIdle()

        vm.judge(Rating.GOOD, 0, 0)
        vm.next(); advanceUntilIdle()

        assertTrue(vm.state.value.finished)
        assertEquals(1, vm.state.value.answered)
        assertEquals(1, vm.state.value.correct)
        assertEquals(0, vm.state.value.remaining)
    }

    // --- Une nouveauté vue trois fois -------------------------------------------------------------

    @Test
    fun `a discovery shows and has the model traced, without a grade`() = runTest(dispatcher) {
        // Rien n'a encore été demandé de mémoire : même un tracé laborieux ne fait ni reprise, ni
        // « à revoir », ni place dans le « % justes ». C'est « Retrouver » qui donne la première note.
        val (vm, progress) = viewModel(progress = FakeProgressDao())
        vm.start(0); advanceUntilIdle()

        val shown = vm.state.value.loaded
        assertTrue(shown is CharacterCard)
        assertEquals(Phase.DISCOVERY, shown!!.card.phase)
        assertEquals("char-1", shown.card.itemId)
        assertTrue(vm.state.value.plan.cards.any { it.phase == Phase.RECALL && it.itemId == "char-1" })
        val planned = vm.state.value.plan.cards.size

        vm.judge(Rating.AGAIN, failedChecks = 3, hintsUsed = 0)
        advanceUntilIdle()

        with(vm.state.value) {
            assertEquals(planned, plan.cards.size)
            assertEquals(1, correct)
            assertEquals(0, firstAnswers)
            assertEquals(0, firstRight)
            assertTrue(missed.isEmpty())
            assertTrue("char-1" in discovered)
        }
        // Un état provisoire, vierge : il retire le caractère des nouveautés sans rien planifier.
        val state = progress.listStates().single { it.itemId == "char-1" && it.skill == Skill.WRITING.name }
        assertNull(state.lastReviewEpochMillis)
        assertEquals(0.0, state.stabilityDays, 0.0)
        val event = progress.listEvents().single()
        assertEquals(Phase.DISCOVERY.name, event.phase)
        assertTrue(event.success)
    }

    @Test
    fun `retrieving offers the answer among neighbours that cannot also be right`() = runTest(dispatcher) {
        // Un voisin qui partage un sens avec la réponse serait une seconde bonne réponse, et un
        // voisin de même glyphe serait la réponse elle-même : ni l'un ni l'autre n'est proposé.
        val sameSense = CharacterEntity(
            id = "char-9", glyph = "同", level = 1, writeLevel = 1, pinyin = "tong",
            meanings = "autre; sens 1", strokeCount = 5, radical = null, decomposition = null, introOrder = 9
        )
        val sameGlyph = CharacterEntity(
            id = "char-10", glyph = "字1", level = 1, writeLevel = 1, pinyin = "zi",
            meanings = "double", strokeCount = 5, radical = null, decomposition = null, introOrder = 10
        )
        val (vm, _) = viewModel(progress = FakeProgressDao(), extra = listOf(sameSense, sameGlyph))
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, 0, 0); advanceUntilIdle()

        vm.next(); advanceUntilIdle()

        val recall = vm.state.value.loaded
        assertTrue(recall is RecallCard)
        recall as RecallCard
        assertEquals(Phase.RECALL, recall.card.phase)
        assertEquals("字1", recall.answer)
        assertEquals("sens 1", recall.meanings)
        assertEquals(3, recall.options.size)
        assertEquals(setOf("字1", "字2", "字3"), recall.options.toSet())
        // Chaque leurre garde son propre sens, pour dire ce qu'on a choisi à la place.
        assertEquals(mapOf("字2" to "sens 2", "字3" to "sens 3"), recall.explanations)
    }

    @Test
    fun `a recall with no neighbour to offer is skipped`() = runTest(dispatcher) {
        // Un seul caractère au niveau : aucune proposition à côté de la réponse. La carte est
        // sautée plutôt que posée avec une seule réponse possible.
        val (vm, _) = viewModel(count = 1, progress = FakeProgressDao())
        vm.start(0); advanceUntilIdle()
        vm.judge(Rating.GOOD, 0, 0); advanceUntilIdle()

        vm.next(); advanceUntilIdle()

        assertTrue(vm.state.value.finished)
        assertNull(vm.state.value.loaded)
    }
}
