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
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * Quitter la séance et y revenir, de bout en bout : de la base à la carte affichée.
 *
 * [fr.hanzicoach.domain.SessionResumeTest] rejoue la journée au niveau du planificateur, en lui
 * donnant les entrées à la main. Deux corrections successives y ont passé tous leurs tests sans
 * atteindre le défaut, parce que ce qui décalait les cartes vivait dans ce que ces entrées ne
 * savaient pas produire — un caractère échu par plusieurs compétences, un retard qui fond dans la
 * journée. Ici rien n'est posé à la main : la séance lit un petit catalogue et une progression,
 * enregistre chaque réponse par le vrai [ReviewRecorder], et c'est une séance **rouverte de zéro**
 * — un nouveau [SessionViewModel] sur la même base — qui doit rendre la carte qu'on avait sous les
 * yeux en quittant.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionResumeEndToEndTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun main() = Dispatchers.setMain(dispatcher)
    @After fun reset() = Dispatchers.resetMain()

    /** Un glyphe d'un seul caractère : les cases d'un mot se retrouvent par leur glyphe. */
    private fun glyph(n: Int) = (0x4E00 + n).toChar().toString()

    private class World(
        val catalog: FakeCatalogDao,
        val progress: FakeProgressDao,
        val settings: FakeSettingsRepository
    )

    /**
     * Une progression plausible : des caractères échus par une, deux ou trois compétences, dont
     * certains en rechute ; des mots en cours ; des déclarations de triage à vérifier ; et de quoi
     * découvrir.
     */
    private fun world(seed: Int, minutes: Int, blocks: Int): World {
        val rng = Random(seed)
        val now = Instant.now()
        fun ago(hours: Long) = now.minus(hours, ChronoUnit.HOURS)

        val characters = (1..90).map { n ->
            CharacterEntity(
                id = "char-$n", glyph = glyph(n), level = 1,
                writeLevel = if (rng.nextInt(3) == 0) null else 1,
                pinyin = "zi${n % 4 + 1}", meanings = "sens $n", strokeCount = rng.nextInt(3, 14),
                radical = null, decomposition = null, introOrder = n
            )
        }
        val words = (1..30).map { n -> listOf(rng.nextInt(1, 40), rng.nextInt(1, 40)).distinct() + listOf(n + 50) }
            .mapIndexed { index, chars -> index + 1 to chars.take(2) }
        val vocabulary = words.map { (n, chars) ->
            VocabularyEntity(
                id = "vocab-$n", hanzi = chars.joinToString("") { glyph(it) }, level = 1,
                pinyin = "ci$n", meanings = "mot $n", glossable = true
            )
        }
        val links = words.flatMap { (n, chars) ->
            chars.mapIndexed { position, c -> CharacterWordEntity("char-$c", "vocab-$n", position) }
        }

        val states = mutableListOf<LearningStateEntity>()
        val events = mutableListOf<ReviewEventEntity>()
        fun state(id: String, type: ItemType, skill: Skill, due: Instant, resisting: Boolean) {
            states += LearningStateEntity(
                itemId = id, itemType = type.name, skill = skill.name, level = 1,
                stabilityDays = if (resisting) rng.nextDouble(.2, .9) else rng.nextDouble(1.0, 20.0),
                difficulty = rng.nextDouble(1.0, 10.0), dueEpochMillis = due.toEpochMilli(),
                lapses = if (resisting) rng.nextInt(4, 8) else rng.nextInt(0, 3),
                lastReviewEpochMillis = now.minus(rng.nextLong(2, 30), ChronoUnit.DAYS).toEpochMilli()
            )
            // La dernière réponse d'un objet en rechute : c'est elle qui décide s'il se ré-enseigne.
            if (resisting) events += ReviewEventEntity(
                itemId = id, itemType = type.name, skill = skill.name, phase = Phase.REVIEW.name,
                rating = "AGAIN", success = rng.nextBoolean(), durationMillis = 1000,
                hintsUsed = 0, wrongStrokes = 0,
                reviewedAt = now.minus(2, ChronoUnit.DAYS).toEpochMilli()
            )
        }

        // Les caractères déjà en cours : leur compétence d'acquisition, souvent la prononciation
        // avec, à la même échéance — c'est ainsi qu'elle s'ouvre.
        for (n in 1..rng.nextInt(20, 45)) {
            val char = characters[n - 1]
            val acquisition = if (char.writeLevel == null) Skill.RECOGNITION else Skill.WRITING
            val due = ago(rng.nextLong(1, 60))
            val resisting = rng.nextInt(4) == 0
            state(char.id, ItemType.CHARACTER, acquisition, due, resisting)
            if (rng.nextBoolean()) state(
                char.id, ItemType.CHARACTER, Skill.TONE,
                if (rng.nextBoolean()) due else ago(rng.nextLong(1, 60)), false
            )
            if (acquisition == Skill.WRITING && rng.nextInt(3) == 0)
                state(char.id, ItemType.CHARACTER, Skill.RECOGNITION, due, false)
        }
        for ((n, _) in words.take(rng.nextInt(0, 12))) {
            state("vocab-$n", ItemType.WORD, Skill.WORD_PRODUCTION, ago(rng.nextLong(1, 60)), rng.nextInt(4) == 0)
        }

        // Des déclarations de triage, semées comme le fait `KnowledgeSeeder` : reconnaissance et
        // prononciation à la même échéance.
        val claims = (46..(46 + rng.nextInt(0, 12))).map { n ->
            val due = ago(rng.nextLong(1, 48))
            state("char-$n", ItemType.CHARACTER, Skill.RECOGNITION, due, false)
            state("char-$n", ItemType.CHARACTER, Skill.TONE, due, false)
            KnowledgeClaimEntity("char-$n", "RECOGNISED", 1, now.minus(3, ChronoUnit.DAYS).toEpochMilli())
        }

        return World(
            catalog = FakeCatalogDao(
                characters = characters,
                vocabulary = vocabulary,
                links = links,
                graphics = characters.map { CharacterGraphicsEntity(it.id, "[]", "[]") }
            ),
            progress = FakeProgressDao(states = states, events = events, claims = claims),
            settings = FakeSettingsRepository(
                UserSettings(
                    sessionMinutes = minutes, dailyBlocks = blocks, charPace = rng.nextInt(2, 8),
                    goalLevel = 2, sentencesEnabled = false
                )
            )
        )
    }

    private fun session(world: World) = SessionViewModel(
        catalog = world.catalog,
        learning = LearningRepository(
            world.catalog, world.progress, world.settings,
            ProgressionRepository(world.catalog, world.progress), dispatcher
        ),
        recorder = ReviewRecorder(world.progress, DirectTransactor),
        settingsRepository = world.settings
    )

    /**
     * Joue la journée entière, blocs compris, en rouvrant une séance neuve devant chaque carte.
     *
     * @return le nombre de cartes jouées, pour vérifier que la journée n'était pas vide.
     */
    private fun TestScope.playDay(seed: Int, minutes: Int, blocks: Int): Int {
        val world = world(seed, minutes, blocks)
        val rng = Random(seed * 31 + 7)
        val vm = session(world)
        vm.start(0); advanceUntilIdle()
        var played = 0
        while (true) {
            val state = vm.state.value
            if (state.finished) {
                if (state.block?.hasLater != true) break
                vm.continueToNextBlock(); advanceUntilIdle()
                continue
            }
            val card = state.loaded!!.card
            // On quitte ici, la carte à l'écran et rien d'enregistré pour elle.
            val back = session(world)
            back.start(0); advanceUntilIdle()
            assertEquals(
                "graine $seed, $minutes min en $blocks bloc(s), carte $played : la carte sous les yeux en quittant",
                card,
                back.state.value.loaded?.card
            )
            // La découverte d'un caractère ou d'un mot ne se rate pas : on la regarde, on la
            // repasse, et l'écran la valide. Le tirage a lieu quand même, pour garder la suite.
            val failed = rng.nextInt(5) == 0 &&
                !(card.phase == Phase.DISCOVERY && card.itemType != ItemType.SENTENCE)
            vm.judge(if (failed) Rating.AGAIN else Rating.GOOD, failedChecks = if (failed) 3 else 0, hintsUsed = 0)
            advanceUntilIdle()
            vm.next(); advanceUntilIdle()
            played++
            check(played < 1000) { "graine $seed : la journée ne se termine pas" }
        }
        return played
    }

    @Test
    fun `a day in one sitting hands back the same card at every interruption`() = runTest(dispatcher) {
        for (seed in 1..30) assertTrue(playDay(seed, minutes = 15, blocks = 1) > 0)
    }

    @Test
    fun `a day in two blocks hands back the same card at every interruption`() = runTest(dispatcher) {
        for (seed in 1..30) assertTrue(playDay(seed, minutes = 30, blocks = 2) > 0)
    }

    @Test
    fun `a day in three blocks hands back the same card at every interruption`() = runTest(dispatcher) {
        for (seed in 1..20) assertTrue(playDay(seed, minutes = 45, blocks = 3) > 0)
    }

    /**
     * Et le doublon signalé ne revient par aucun chemin : un objet, une carte, hors rattrapage et
     * hors « Retrouver » d'une nouveauté.
     */
    @Test
    fun `no item shows up twice in a day, recovery and recall aside`() = runTest(dispatcher) {
        for (seed in 1..30) {
            val world = world(seed, minutes = 30, blocks = 1)
            val vm = session(world)
            vm.start(0); advanceUntilIdle()
            val firstPass = vm.state.value.plan.cards
                .filterNot { it.phase == Phase.RECOVERY || it.phase == Phase.RECALL }
            assertEquals("graine $seed", firstPass.map { it.itemId }.distinct(), firstPass.map { it.itemId })
        }
    }
}
