package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.domain.Attempt
import fr.hanzicoach.domain.Card
import fr.hanzicoach.domain.FsrsScheduler
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.StudyDay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Ce qu'une réponse laisse derrière elle.
 *
 * La seule pièce qui écrit la progression, donc la seule dont une erreur se paie en travail
 * perdu plutôt qu'en affichage faux.
 */
class ReviewRecorderTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.of(2026, 4, 20)
    private val now: Instant = today.atTime(LocalTime.of(10, 0)).atZone(zone).toInstant()

    /** Le début de la journée d'étude, à 4 h et non à minuit (voir [StudyDay]). */
    private fun startOfDay(day: LocalDate = today): Long =
        day.atTime(StudyDay.START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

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

    private fun recorder(progress: FakeProgressDao = FakeProgressDao()) = ReviewRecorder(progress, DirectTransactor)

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

    // --- Ce qu'une réponse écrit ----------------------------------------------------------------

    private val attempt = Attempt(strokeCount = 6, wrongStrokes = 0, hintsUsed = 0, elapsedMillis = 3000)

    private fun card(
        id: String = "char-1",
        skill: Skill = Skill.WRITING,
        phase: Phase = Phase.REVIEW,
        itemType: ItemType = ItemType.CHARACTER
    ) = Card(id, itemType, skill, phase, estimatedSeconds = 30)

    @Test
    fun `a review writes its state and its journal entry`() = runTest {
        val progress = FakeProgressDao()
        val next = recorder(progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertNotNull(next)
        assertEquals(next!!.stabilityDays, progress.listStates()
            .single { it.skill == Skill.WRITING.name }.stabilityDays, 1e-9)
        assertEquals(1, progress.listEvents().size)
        assertEquals("REVIEW", progress.listEvents().single().phase)
    }

    @Test
    fun `a discovery is journaled but only leaves a provisional state, due at once`() = runTest {
        // Le modèle vient d'être montré et repassé : rien n'a encore été demandé de mémoire. L'état
        // retire le caractère des nouveautés ; « Retrouver » lui donnera sa première note.
        val progress = FakeProgressDao()
        val next = recorder(progress).record(
            card(phase = Phase.DISCOVERY), Rating.GOOD, attempt, level = 1, retention = .9, now = now
        )

        val saved = progress.listStates().single { it.skill == Skill.WRITING.name }
        assertEquals(0.0, saved.stabilityDays, 1e-9)
        assertNull(saved.lastReviewEpochMillis)
        assertEquals(now.toEpochMilli(), saved.dueEpochMillis)
        assertEquals(now, next!!.dueAt)
        assertEquals("DISCOVERY", progress.listEvents().single().phase)
    }

    @Test
    fun `recall gives the discovery its first grade`() = runTest {
        val progress = FakeProgressDao()
        val recorder = recorder(progress)
        val later = now.plusSeconds(90)
        recorder.record(card(phase = Phase.DISCOVERY), Rating.GOOD, attempt, level = 1, retention = .9, now = now)
        val graded = recorder.record(
            card(phase = Phase.RECALL), Rating.GOOD, attempt, level = 1, retention = .9, now = later
        )

        // Une vraie première note — quelques jours —, pas une révision du jour même.
        val first = FsrsScheduler().review(
            LearningState("char-1", Skill.WRITING, ItemType.CHARACTER, 1), Rating.GOOD, later, .9
        )
        assertEquals(first.stabilityDays, graded!!.stabilityDays, 1e-9)
        assertTrue(graded.stabilityDays > 1.0)
        assertEquals(listOf("DISCOVERY", "RECALL"), progress.listEvents().map { it.phase })
    }

    @Test
    fun `a sentence is discovered by answering, so its discovery stays graded`() = runTest {
        val progress = FakeProgressDao()
        val next = recorder(progress).record(
            card(id = "sent-1", skill = Skill.CLOZE, phase = Phase.DISCOVERY, itemType = ItemType.SENTENCE),
            Rating.GOOD, attempt, level = 1, retention = .9, now = now
        )

        assertTrue(next!!.stabilityDays > 0.0)
        assertNotNull(progress.listStates().single().lastReviewEpochMillis)
    }

    @Test
    fun `a disproved claim is revoked and its states are cleared`() = runTest {
        // Le caractère repart en découverte complète plutôt que de rester une révision ratée de
        // plus — et rien n'est promis, faute d'échéance que quiconque tiendrait.
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-1", Skill.TONE)
            ),
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )

        val next = recorder(progress).record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.AGAIN, attempt, level = 1, retention = .9, now = now
        )

        assertNull(next)
        assertTrue(progress.activeClaimsOnce().isEmpty())
        assertTrue(progress.listStates().isEmpty())
    }

    @Test
    fun `a disproved writing claim also clears the writing it had seeded`() = runTest {
        // Gardé, l'état d'écriture tenait le caractère hors de la découverte, et il revenait en
        // écriture de mémoire alors qu'on venait de ne pas le reconnaître.
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-1", Skill.TONE),
                state("char-1", Skill.WRITING)
            ),
            claims = listOf(KnowledgeClaimEntity("char-1", "WRITTEN", 1, now.toEpochMilli()))
        )

        recorder(progress).record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.AGAIN, attempt, level = 1, retention = .9, now = now
        )

        assertTrue(progress.listStates().isEmpty())
    }

    @Test
    fun `a retry is journaled but the first answer of the day keeps the grade`() = runTest {
        // Seule la première réponse du jour compte pour FSRS : notée, la reprise réussie effaçait
        // l'échec et la carte repartait comme sue.
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING)))
        val recorder = recorder(progress)
        val failed = recorder.record(card(), Rating.AGAIN, attempt, level = 1, retention = .9, now = now)
        val retried = recorder.record(
            card(phase = Phase.RECOVERY), Rating.GOOD, attempt, level = 1, retention = .9,
            now = now.plusSeconds(120)
        )

        val saved = progress.listStates().single { it.skill == Skill.WRITING.name }
        assertEquals(failed!!.stabilityDays, saved.stabilityDays, 1e-9)
        assertEquals(failed.dueAt.toEpochMilli(), saved.dueEpochMillis)
        assertEquals(failed.lapses, saved.lapses)
        assertEquals(now.toEpochMilli(), saved.lastReviewEpochMillis)
        // L'échéance annoncée après la reprise est celle que la première réponse a fixée.
        assertEquals(failed.dueAt, retried!!.dueAt)
        assertEquals(listOf("REVIEW", "RECOVERY"), progress.listEvents().map { it.phase })
    }

    @Test
    fun `a retry after a disproved claim brings no state back`() = runTest {
        // Recréé par la reprise, l'état de reconnaissance tenait le caractère hors de la découverte.
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.RECOGNITION), state("char-1", Skill.TONE)),
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )
        val recorder = recorder(progress)
        recorder.record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.AGAIN, attempt, level = 1, retention = .9, now = now
        )
        val retried = recorder.record(
            card(skill = Skill.RECOGNITION, phase = Phase.RECOVERY),
            Rating.GOOD, attempt, level = 1, retention = .9, now = now.plusSeconds(120)
        )

        assertNull(retried)
        assertTrue(progress.listStates().isEmpty())
        assertEquals(listOf("VERIFICATION", "RECOVERY"), progress.listEvents().map { it.phase })
    }

    @Test
    fun `a review is written in a single transaction`() = runTest {
        // L'état FSRS, le journal et les effets d'une vérification ratée vont ensemble : écrits à
        // part, une interruption entre deux laissait l'état avancé sans sa ligne de journal.
        val fake = FakeProgressDao(
            states = listOf(state("char-1", Skill.RECOGNITION), state("char-1", Skill.TONE)),
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )
        var inside = false
        val outside = mutableListOf<String>()
        val watched = object : ProgressDao by fake {
            override suspend fun save(state: LearningStateEntity) {
                if (!inside) outside += "save"
                fake.save(state)
            }

            override suspend fun record(event: ReviewEventEntity) {
                if (!inside) outside += "record"
                fake.record(event)
            }

            override suspend fun revokeClaim(charId: String, now: Long) {
                if (!inside) outside += "revokeClaim"
                fake.revokeClaim(charId, now)
            }

            override suspend fun deleteState(itemId: String, skill: String) {
                if (!inside) outside += "deleteState"
                fake.deleteState(itemId, skill)
            }
        }
        val transactor = Transactor { block -> inside = true; try { block() } finally { inside = false } }

        ReviewRecorder(watched, transactor).record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.AGAIN, attempt, level = 1, retention = .9, now = now
        )

        assertTrue("écritures hors transaction : $outside", outside.isEmpty())
        assertEquals(1, fake.listEvents().size)
    }

    @Test
    fun `a confirmed claim keeps its state and its next due date`() = runTest {
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.RECOGNITION)),
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )

        val next = recorder(progress).record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.GOOD, attempt, level = 1, retention = .9, now = now
        )

        assertNotNull(next)
        assertTrue(next!!.dueAt.isAfter(now))
        assertEquals(1, progress.activeClaimsOnce().size)
    }

    @Test
    fun `pronunciation opens once the skill is validated, on the same day it would return`() = runTest {
        val progress = FakeProgressDao()
        val next = recorder(progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        val tone = progress.listStates().single { it.skill == Skill.TONE.name }
        assertEquals(next!!.dueAt.toEpochMilli(), tone.dueEpochMillis)
    }

    @Test
    fun `pronunciation stays shut while the skill is not validated`() = runTest {
        val progress = FakeProgressDao()
        recorder(progress)
            .record(card(), Rating.AGAIN, attempt, level = 1, retention = .9, now = now)

        assertTrue(progress.listStates().none { it.skill == Skill.TONE.name })
    }

    @Test
    fun `pronunciation is never opened twice`() = runTest {
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.TONE, stability = 30.0, dueAt = now.plusSeconds(999_999)))
        )
        val existing = progress.listStates().single()

        recorder(progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertEquals(existing, progress.listStates().single { it.skill == Skill.TONE.name })
    }

    @Test
    fun `a pronunciation card does not open a pronunciation of its own`() = runTest {
        val progress = FakeProgressDao()
        recorder(progress)
            .record(card(skill = Skill.TONE), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertEquals(listOf(Skill.TONE.name), progress.listStates().map { it.skill })
    }

    @Test
    fun `free review journals the card and changes nothing else`() = runTest {
        val progress = FakeProgressDao()
        recorder(progress).recordPractice(card(), Rating.AGAIN, attempt, now)

        assertTrue(progress.listStates().isEmpty())
        assertEquals("PRACTICE", progress.listEvents().single().phase)
    }

    // --- Triage --------------------------------------------------------------------------------

    @Test
    fun `applying a triage records both the claims and their seeded states`() = runTest {
        val progress = FakeProgressDao()
        val refs = (1..3).map {
            fr.hanzicoach.domain.CharacterRef("char-$it", level = 1, writeLevel = 1, introOrder = it, strokeCount = 5)
        }
        val declarations = refs.map {
            fr.hanzicoach.domain.Declaration(it, fr.hanzicoach.domain.Claim.RECOGNISED)
        }

        recorder(progress).applyTriage(declarations, now, verificationsPerDay = 2)

        assertEquals(3, progress.activeClaimsOnce().size)
        assertTrue(progress.listStates().isNotEmpty())
        // Les vérifications sont étalées : elles ne peuvent pas toutes échoir le même jour, sans
        // quoi la file de vérification ne se résorberait jamais.
        assertTrue(progress.listStates().map { it.dueEpochMillis }.distinct().size > 1)
    }

    @Test
    fun `an empty triage writes nothing at all`() = runTest {
        val progress = FakeProgressDao()
        recorder(progress).applyTriage(emptyList(), now)
        assertTrue(progress.writes.isEmpty())
    }

    // --- Compteurs du jour ---------------------------------------------------------------------

    @Test
    fun `the answers of the day ignore free review`() = runTest {
        val progress = FakeProgressDao(
            events = listOf(
                event("char-1", Skill.WRITING, at = now),
                event("char-2", Skill.WRITING, phase = Phase.PRACTICE, at = now),
                event("char-3", Skill.WRITING, at = now.minusSeconds(86_400 * 2))
            )
        )
        assertEquals(1, recorder(progress).answeredToday(now))
    }

    /** Une réponse donnée entre minuit et 4 h compte pour la soirée qu'elle prolonge, pas pour ce jour. */
    @Test
    fun `the day starts at 4 am in the device's own zone`() = runTest {
        val justAfterFour = today.atTime(LocalTime.of(4, 5)).atZone(zone).toInstant()
        val progress = FakeProgressDao(
            events = listOf(
                event("char-1", Skill.WRITING, at = justAfterFour),
                event("char-2", Skill.WRITING, at = Instant.ofEpochMilli(startOfDay() - 1)),
                event("char-3", Skill.WRITING, at = today.atTime(LocalTime.of(0, 30)).atZone(zone).toInstant())
            )
        )
        assertEquals(1, recorder(progress).answeredToday(now))
    }

    @Test
    fun `everything already met can be replayed, whatever its nature`() = runTest {
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.WRITING),
                state("char-1", Skill.TONE),
                state("vocab-1", Skill.WORD_PRODUCTION, itemType = ItemType.WORD)
            )
        )
        // Deux objets, trois états : c'est bien ce qui se rejoue qu'on compte.
        assertEquals(2, recorder(progress).knownItemCount())
    }

    /** Choisie après le triage, la durée de séance réétale ce qui reste à vérifier. */
    @Test
    fun `claims still to verify are spread again on the new daily rate`() = runTest {
        val claimedAt = now.toEpochMilli()
        val progress = FakeProgressDao(
            states = (1..4).map { n ->
                LearningStateEntity(
                    itemId = "char-$n", itemType = "CHARACTER", skill = Skill.RECOGNITION.name, level = 1,
                    stabilityDays = 3.0, difficulty = 5.0, dueEpochMillis = claimedAt + (n - 1) * 86_400_000L,
                    lapses = 0, lastReviewEpochMillis = claimedAt
                )
            },
            claims = (1..4).map { KnowledgeClaimEntity("char-$it", "RECOGNISED", 1, claimedAt) }
        )

        recorder(progress).spreadClaims(verificationsPerDay = 2, now = now)

        val days = progress.listStates().sortedBy { it.itemId }
            .map { (it.dueEpochMillis - claimedAt) / 86_400_000L }
        assertEquals(listOf(0L, 0L, 1L, 1L), days)
    }
}
