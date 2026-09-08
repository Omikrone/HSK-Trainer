package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.domain.Attempt
import fr.hanzicoach.domain.Card
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Le dépôt d'apprentissage : ce que la journée propose, et ce qu'une réponse écrit.
 *
 * C'est la pièce la plus dense de l'application et elle n'avait aucun test, faute de pouvoir lui
 * donner une base. Ses commentaires racontent pourtant une demi-douzaine de bugs déjà corrigés
 * une fois — les deux portes de la découverte, le vocabulaire du HSK 5 qui s'arrêtait net, la
 * déclaration infirmée qui restait une révision ratée. Rien ne les empêchait de revenir.
 */
class LearningRepositoryTest {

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

    private fun repository(
        catalog: FakeCatalogDao = FakeCatalogDao(),
        progress: FakeProgressDao = FakeProgressDao(),
        settings: FakeSettingsRepository = FakeSettingsRepository()
    ) = LearningRepository(catalog, progress, settings)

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

    // --- Découverte : chaque exigence a sa porte -----------------------------------------------

    @Test
    fun `a character already recognised is still owed its stroke order`() = runTest {
        // Reconnaître n'est pas savoir tracer : tant que le standard demande l'écriture, le
        // caractère reste à découvrir de ce côté-là.
        val catalog = FakeCatalogDao(characters = listOf(char(1, writeLevel = 1)))
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.RECOGNITION)))

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertEquals(listOf("char-1"), plan.input.neverSeen.map { it.id })
    }

    @Test
    fun `a character already written is never discovered again by recognition`() = runTest {
        // L'inverse : savoir tracer contient savoir reconnaître, la porte se ferme des deux côtés.
        val catalog = FakeCatalogDao(characters = listOf(char(1, writeLevel = null)))
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING)))

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeen.isEmpty())
    }

    @Test
    fun `the journal closes the door even when the state has gone missing`() = runTest {
        // Une restauration incomplète peut avoir perdu l'état ; le journal, lui, garde la trace de
        // ce qui a été enseigné. Sans ce recours, on réapprend ce qui est déjà su.
        val catalog = FakeCatalogDao(characters = listOf(char(1)))
        val progress = FakeProgressDao(
            events = listOf(event("char-1", Skill.WRITING, at = now.minusSeconds(400_000)))
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeen.isEmpty())
    }

    @Test
    fun `a character declared at triage is not also discovered before it is confirmed`() = runTest {
        val catalog = FakeCatalogDao(characters = listOf(char(1), char(2)))
        val progress = FakeProgressDao(
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertEquals(listOf("char-2"), plan.input.neverSeen.map { it.id })
        assertEquals(listOf("char-1"), plan.input.unverifiedClaims.map { it.ref.id })
    }

    @Test
    fun `a claim already confirmed today is no longer waiting`() = runTest {
        val catalog = FakeCatalogDao(characters = listOf(char(1)))
        val progress = FakeProgressDao(
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli())),
            events = listOf(event("char-1", Skill.RECOGNITION, phase = Phase.VERIFICATION))
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.unverifiedClaims.isEmpty())
    }

    @Test
    fun `what was answered this morning is not discovered again this afternoon`() = runTest {
        val catalog = FakeCatalogDao(characters = listOf(char(1), char(2)))
        val progress = FakeProgressDao(
            events = listOf(event("char-1", Skill.RECOGNITION, phase = Phase.DISCOVERY, at = now))
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertFalse("char-1" in plan.input.neverSeen.map { it.id })
    }

    @Test
    fun `the discovery queue follows the curriculum, tracing before plain reading`() = runTest {
        // Le catalogue place devant ce que le standard exigera à l'écrit d'ici au niveau visé.
        val catalog = FakeCatalogDao(
            characters = listOf(
                char(1, writeLevel = null),
                char(2, writeLevel = 1),
                char(3, writeLevel = null),
                char(4, writeLevel = 1)
            )
        )

        val plan = repository(catalog).openDay(settings(charPace = 4), now)

        assertEquals(
            listOf("char-2", "char-4", "char-1", "char-3"),
            plan.input.neverSeen.map { it.id }
        )
    }

    /**
     * Le vocabulaire du HSK 5 s'arrêtait net, et c'est cette borne qui l'expliquait.
     *
     * Le parcours des mots repart de l'offset zéro à chaque séance, et les mots déjà vus en
     * occupent la tête. Une borne fixe de vingt pages devenait donc un plafond de deux mille
     * mots : au-delà, on n'atteignait plus que du déjà-vu, aucun mot neuf n'était trouvé, et
     * plus rien ne se débloquait — sans qu'aucun message ne l'explique. La borne est relative à
     * ce qui est déjà vu, et c'est ce que ce test tient.
     */
    @Test
    fun `a vocabulary of thousands of known words still yields the next new one`() = runTest {
        val seen = 2_200
        val total = seen + 10
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = null), char(2, writeLevel = null)),
            vocabulary = (1..total).map { word(it, listOf(1, 2)) },
            links = (1..total).flatMap { links(it, listOf(1, 2)) }
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-2", Skill.RECOGNITION)
            ) + (1..seen).map { state("vocab-$it", Skill.RECOGNITION, itemType = ItemType.WORD) },
            events = listOf(
                event("char-1", Skill.RECOGNITION, at = now.minusSeconds(200_000)),
                event("char-2", Skill.RECOGNITION, at = now.minusSeconds(200_000))
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeenWords.isNotEmpty())
        assertTrue(plan.input.neverSeenWords.none { it.id in (1..seen).map { n -> "vocab-$n" } })
    }

    // --- Déblocage du vocabulaire ---------------------------------------------------------------

    @Test
    fun `a word waits until every one of its characters is acquired`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = null), char(2, writeLevel = null)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        // 字1 est acquis, 字2 ne l'est pas encore.
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.RECOGNITION, stability = 5.0)),
            events = listOf(event("char-1", Skill.RECOGNITION, at = now.minusSeconds(200_000)))
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeenWords.isEmpty())
    }

    @Test
    fun `a word whose characters are all read is offered as a recognition card`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = null), char(2, writeLevel = null)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-2", Skill.RECOGNITION)
            ),
            events = listOf(
                event("char-1", Skill.RECOGNITION, at = now.minusSeconds(200_000)),
                event("char-2", Skill.RECOGNITION, at = now.minusSeconds(200_000))
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        // Un caractère en lecture seule ne peut pas porter une case de tracé : le mot se reconnaît.
        assertEquals(listOf("vocab-1"), plan.input.neverSeenWords.map { it.id })
        assertFalse(plan.input.neverSeenWords.single().written)
    }

    @Test
    fun `reading its characters is not enough for a word the standard makes one write`() = runTest {
        // Le mot se trace, donc ses caractères sont exigés **en écriture** : la reconnaissance ne
        // les couvre pas, et le mot reste verrouillé.
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = 1), char(2, writeLevel = 1)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-2", Skill.RECOGNITION)
            ),
            events = listOf(
                event("char-1", Skill.RECOGNITION, at = now.minusSeconds(200_000)),
                event("char-2", Skill.RECOGNITION, at = now.minusSeconds(200_000))
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeenWords.isEmpty())
    }

    @Test
    fun `what was taught today unlocks nothing before tomorrow`() = runTest {
        // Sans cela la file de découverte changerait d'une reprise à l'autre dans la même journée.
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = null), char(2, writeLevel = null)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-2", Skill.RECOGNITION)
            ),
            events = listOf(
                event("char-1", Skill.RECOGNITION, at = now.minusSeconds(200_000)),
                // Celui-ci vient d'être découvert ce matin.
                event("char-2", Skill.RECOGNITION, phase = Phase.DISCOVERY, at = now)
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertTrue(plan.input.neverSeenWords.isEmpty())
    }

    @Test
    fun `a word already met in recognition is still owed its production card`() = runTest {
        // Le jour où l'objectif monte, les caractères du mot entrent dans la liste 书写 : le mot
        // change de nature et doit être découvert en production. Un seul ensemble « déjà vu »
        // l'aurait laissé pour toujours du mauvais côté de la validation du niveau.
        val catalog = FakeCatalogDao(
            characters = listOf(char(1, writeLevel = 2), char(2, writeLevel = 2)),
            vocabulary = listOf(word(1, listOf(1, 2))),
            links = links(1, listOf(1, 2))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.WRITING),
                state("char-2", Skill.WRITING),
                state("vocab-1", Skill.RECOGNITION, itemType = ItemType.WORD)
            ),
            events = listOf(
                event("char-1", Skill.WRITING, at = now.minusSeconds(200_000)),
                event("char-2", Skill.WRITING, at = now.minusSeconds(200_000))
            )
        )

        val plan = repository(catalog, progress).openDay(settings(goalLevel = 2), now)

        assertEquals(listOf("vocab-1"), plan.input.neverSeenWords.map { it.id })
        assertTrue(plan.input.neverSeenWords.single().written)
    }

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
        val next = repository(progress = progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertNotNull(next)
        assertEquals(next!!.stabilityDays, progress.listStates()
            .single { it.skill == Skill.WRITING.name }.stabilityDays, 1e-9)
        assertEquals(1, progress.listEvents().size)
        assertEquals("REVIEW", progress.listEvents().single().phase)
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

        val next = repository(progress = progress).record(
            card(skill = Skill.RECOGNITION, phase = Phase.VERIFICATION),
            Rating.AGAIN, attempt, level = 1, retention = .9, now = now
        )

        assertNull(next)
        assertTrue(progress.activeClaimsOnce().isEmpty())
        assertTrue(progress.listStates().isEmpty())
    }

    @Test
    fun `a confirmed claim keeps its state and its next due date`() = runTest {
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.RECOGNITION)),
            claims = listOf(KnowledgeClaimEntity("char-1", "RECOGNISED", 1, now.toEpochMilli()))
        )

        val next = repository(progress = progress).record(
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
        val next = repository(progress = progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        val tone = progress.listStates().single { it.skill == Skill.TONE.name }
        assertEquals(next!!.dueAt.toEpochMilli(), tone.dueEpochMillis)
    }

    @Test
    fun `pronunciation stays shut while the skill is not validated`() = runTest {
        val progress = FakeProgressDao()
        repository(progress = progress)
            .record(card(), Rating.AGAIN, attempt, level = 1, retention = .9, now = now)

        assertTrue(progress.listStates().none { it.skill == Skill.TONE.name })
    }

    @Test
    fun `pronunciation is never opened twice`() = runTest {
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.TONE, stability = 30.0, dueAt = now.plusSeconds(999_999)))
        )
        val existing = progress.listStates().single()

        repository(progress = progress)
            .record(card(), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertEquals(existing, progress.listStates().single { it.skill == Skill.TONE.name })
    }

    @Test
    fun `a pronunciation card does not open a pronunciation of its own`() = runTest {
        val progress = FakeProgressDao()
        repository(progress = progress)
            .record(card(skill = Skill.TONE), Rating.GOOD, attempt, level = 1, retention = .9, now = now)

        assertEquals(listOf(Skill.TONE.name), progress.listStates().map { it.skill })
    }

    @Test
    fun `free review journals the card and changes nothing else`() = runTest {
        val progress = FakeProgressDao()
        repository(progress = progress).recordPractice(card(), Rating.AGAIN, attempt, now)

        assertTrue(progress.listStates().isEmpty())
        assertEquals("PRACTICE", progress.listEvents().single().phase)
    }

    // --- Le rythme du jour ------------------------------------------------------------------------

    @Test
    fun `the pace is settled once a day, not once per opening`() = runTest {
        val catalog = FakeCatalogDao(characters = (1..30).map { char(it) })
        val settings = FakeSettingsRepository()
        // Le retard écrase le budget : le rythme doit descendre, mais une fois seulement.
        val progress = FakeProgressDao(
            states = (1..30).map { state("char-$it", Skill.WRITING, dueAt = now.minusSeconds(86_400)) }
        )
        val repository = repository(catalog, progress, settings)

        val yesterday = settings(charPace = 5, paceUpdatedEpochDay = today.toEpochDay() - 1)
        val first = repository.openDay(yesterday, now)
        assertEquals(4, first.pace.charPace)
        assertEquals(1, settings.writes)

        // Rouvrir l'après-midi relit le retard sans réappliquer de cran.
        val second = repository.openDay(settings.current, now.plusSeconds(3600))
        assertEquals(4, second.pace.charPace)
        assertEquals(1, settings.writes)
    }

    @Test
    fun `a day that settles on the same values writes nothing`() = runTest {
        val catalog = FakeCatalogDao(characters = (1..30).map { char(it) })
        val settings = FakeSettingsRepository()
        val repository = repository(catalog, FakeProgressDao(), settings)

        repository.openDay(settings(charPace = 5), now)

        assertEquals(0, settings.writes)
    }

    @Test
    fun `triage declarations do not count as a backlog before they are confirmed`() = runTest {
        // Leurs états sont amorcés échus : comptés dans le retard, ils faisaient s'effondrer le
        // rythme au lendemain d'un triage un peu généreux, pour un retard qui n'existe pas.
        val catalog = FakeCatalogDao(characters = (1..40).map { char(it) })
        val declared = (1..40).map { KnowledgeClaimEntity("char-$it", "RECOGNISED", 1, now.toEpochMilli()) }
        val progress = FakeProgressDao(
            states = (1..40).map {
                state("char-$it", Skill.RECOGNITION, dueAt = now.minusSeconds(86_400))
            },
            claims = declared
        )
        val settings = FakeSettingsRepository()

        val day = repository(catalog, progress, settings)
            .openDay(settings(charPace = 5, paceUpdatedEpochDay = today.toEpochDay() - 1), now)

        assertEquals(0f, day.pace.characters.load, 1e-6f)
        assertEquals(5, day.pace.charPace)
    }

    @Test
    fun `the snapshot explains the pace without writing anything`() = runTest {
        // L'écran des réglages lit les réglages en flux : une écriture déclenchée par cette
        // lecture se rappellerait sans fin.
        val catalog = FakeCatalogDao(characters = (1..30).map { char(it) })
        val progress = FakeProgressDao(
            states = (1..30).map { state("char-$it", Skill.WRITING, dueAt = now.minusSeconds(86_400)) }
        )
        val settings = FakeSettingsRepository()

        val snapshot = repository(catalog, progress, settings)
            .paceSnapshot(settings(charPace = 5, paceUpdatedEpochDay = today.toEpochDay() - 1), now)

        assertNotNull(snapshot.characters.reason)
        assertEquals(0, settings.writes)
    }

    // --- Rythme du vocabulaire et avancement -------------------------------------------------

    @Test
    fun `the word pace follows the shape of the level, not a fixed number`() = runTest {
        // Deux caractères, quatre mots à carte : deux mots par caractère introduit.
        val catalog = FakeCatalogDao(
            characters = listOf(char(1), char(2)),
            vocabulary = (1..4).map { word(it, listOf(1, 2)) },
            links = (1..4).flatMap { links(it, listOf(1, 2)) }
        )
        assertEquals(6, repository(catalog).wordsPerDay(level = 1, newCharsPerDay = 3, goalLevel = 1))
    }

    @Test
    fun `no new characters means no new words`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1)),
            vocabulary = listOf(word(1, listOf(1)))
        )
        assertEquals(0, repository(catalog).wordsPerDay(level = 1, newCharsPerDay = 0, goalLevel = 1))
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

        val status = repository(catalog, progress).levelStatus(level = 1, goalLevel = 1)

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
        val repository = repository(catalog, progress)

        assertEquals(0, repository.levelStatus(level = 1, goalLevel = 1).written)
        assertEquals(0, repository.goalWorkload(goalLevel = 1).toDiscoverWritten)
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

        repository(progress = progress).applyTriage(declarations, now, verificationsPerDay = 2)

        assertEquals(3, progress.activeClaimsOnce().size)
        assertTrue(progress.listStates().isNotEmpty())
        // Les vérifications sont étalées : elles ne peuvent pas toutes échoir le même jour, sans
        // quoi la file de vérification ne se résorberait jamais.
        assertTrue(progress.listStates().map { it.dueEpochMillis }.distinct().size > 1)
    }

    @Test
    fun `an empty triage writes nothing at all`() = runTest {
        val progress = FakeProgressDao()
        repository(progress = progress).applyTriage(emptyList(), now)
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
        assertEquals(1, repository(progress = progress).answeredToday(now))
    }

    @Test
    fun `the day starts at midnight in the device's own zone`() = runTest {
        val justAfterMidnight = today.atTime(LocalTime.of(0, 5)).atZone(zone).toInstant()
        val progress = FakeProgressDao(
            events = listOf(
                event("char-1", Skill.WRITING, at = justAfterMidnight),
                event("char-2", Skill.WRITING, at = Instant.ofEpochMilli(startOfDay() - 1))
            )
        )
        assertEquals(1, repository(progress = progress).answeredToday(now))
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
        assertEquals(2, repository(progress = progress).knownItemCount())
    }

    // --- L'horizon du jour ------------------------------------------------------------------------

    @Test
    fun `a card falling due tonight is already part of this morning's day`() = runTest {
        val tonight = today.atTime(LocalTime.of(21, 0)).atZone(zone).toInstant()
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING, dueAt = tonight)))

        val plan = repository(progress = progress).openDay(settings(), now)

        assertTrue(plan.input.dayEnd.isAfter(tonight))
        assertEquals(1, plan.input.states.count { !it.dueAt.isAfter(plan.input.dayEnd) })
    }

    @Test
    fun `a card falling due tomorrow is not`() = runTest {
        val tomorrow = today.plusDays(1).atTime(LocalTime.of(6, 0)).atZone(zone).toInstant()
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING, dueAt = tomorrow)))

        val plan = repository(progress = progress).openDay(settings(), now)

        assertTrue(plan.input.dayEnd.isBefore(tomorrow))
    }
}
