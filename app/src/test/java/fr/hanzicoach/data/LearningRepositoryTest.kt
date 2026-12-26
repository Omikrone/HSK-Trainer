package fr.hanzicoach.data

import fr.hanzicoach.data.catalog.CharacterEntity
import fr.hanzicoach.data.catalog.CharacterWordEntity
import fr.hanzicoach.data.catalog.SentenceEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.data.catalog.VocabularyEntity
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Ce que la journée propose, et le rythme qui l'a décidée.
 *
 * Ses commentaires racontent une demi-douzaine de bugs déjà corrigés une fois — les deux portes
 * de la découverte, le vocabulaire du HSK 5 qui s'arrêtait net, le rythme qui s'effondrait au
 * lendemain d'un triage généreux. Rien ne les empêchait de revenir.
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
        dueAt: Instant = now,
        lapses: Int = 0
    ) = LearningStateEntity(
        itemId = id, itemType = itemType.name, skill = skill.name, level = level,
        stabilityDays = stability, difficulty = 5.0, dueEpochMillis = dueAt.toEpochMilli(),
        lapses = lapses, lastReviewEpochMillis = now.minusSeconds(86_400).toEpochMilli()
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
    ) = LearningRepository(catalog, progress, settings, ProgressionRepository(catalog, progress))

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



    /**
     * Une phrase disparue du catalogue ne reste pas dans la séance.
     *
     * Son état est dû, donc la séance la planifie ; la carte ne peut pas s'afficher faute de
     * phrase, elle est sautée sans être enregistrée, et son prix est pourtant déduit du budget du
     * jour — tous les jours.
     */
    @Test
    fun `a state whose sentence left the catalogue is left out of the day`() = runTest {
        val catalog = FakeCatalogDao(
            characters = listOf(char(1)),
            sentences = listOf(
                SentenceEntity("sent-1", "字1。", "Une phrase.", 1, "vocab-1", 0, 1)
            )
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("sent-1", Skill.CLOZE, itemType = ItemType.SENTENCE),
                state("sent-disparue", Skill.CLOZE, itemType = ItemType.SENTENCE)
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertEquals(listOf("sent-1"), plan.input.states.map { it.itemId })
    }

    // --- Reprendre depuis le début : une fois, pas tous les jours ------------------------------

    /**
     * Un caractère repris avec succès hier n'est pas à reprendre aujourd'hui.
     *
     * C'est le bug qui faisait revenir 新 en « on reprend depuis le début » à chaque séance : après
     * quatre rechutes, la difficulté FSRS est au plafond, et une reprise parfaitement réussie ne
     * remonte la stabilité qu'aux trois quarts d'une journée. L'objet « résiste » donc encore le
     * lendemain, et rien de ce que l'utilisateur faisait ne pouvait y changer quoi que ce soit.
     */
    @Test
    fun `a character re-taught successfully is not owed another re-teaching`() = runTest {
        val catalog = FakeCatalogDao(characters = listOf(char(1)))
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.WRITING, stability = 0.7, lapses = 4)),
            events = listOf(
                event("char-1", Skill.WRITING, phase = Phase.RELEARNING, at = now.minusSeconds(86_400))
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        // Il rechute toujours au sens de la stabilité — ce n'est pas la question.
        assertTrue(plan.input.states.single { it.itemId == "char-1" }.resists)
        assertEquals(emptySet<Pair<String, Skill>>(), plan.input.lastMissed)
    }

    /** Raté de nouveau, en revanche, il est bien à reprendre — et son prix est connu. */
    @Test
    fun `a character missed again is offered for re-teaching`() = runTest {
        val catalog = FakeCatalogDao(characters = listOf(char(1, strokes = 13)))
        val progress = FakeProgressDao(
            states = listOf(state("char-1", Skill.WRITING, stability = 0.3, lapses = 4)),
            events = listOf(
                event(
                    "char-1", Skill.WRITING, success = false, at = now.minusSeconds(86_400)
                )
            )
        )

        val plan = repository(catalog, progress).openDay(settings(), now)

        assertEquals(setOf("char-1" to Skill.WRITING), plan.input.lastMissed)
        assertEquals(mapOf("char-1" to 13), plan.input.teachingSizes)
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

    // --- Les nouveautés du jour : arrêtées à la première ouverture -------------------------------

    /**
     * Trois caractères en lecture seule, deux mots ; le troisième caractère, raté hier, est sous le
     * seuil et tient le second mot verrouillé. On ouvre la journée, puis on le révise avec succès.
     */
    private suspend fun dayWithReviewThatUnlocksAWord(): Pair<LearningRepository, FakeSettingsRepository> {
        val catalog = FakeCatalogDao(
            characters = (1..3).map { char(it, writeLevel = null) },
            vocabulary = listOf(word(1, listOf(1, 2)), word(2, listOf(1, 3))),
            links = links(1, listOf(1, 2)) + links(2, listOf(1, 3))
        )
        val progress = FakeProgressDao(
            states = listOf(
                state("char-1", Skill.RECOGNITION),
                state("char-2", Skill.RECOGNITION),
                state("char-3", Skill.RECOGNITION, stability = .5)
            ),
            events = (1..3).map { event("char-$it", Skill.RECOGNITION, at = now.minusSeconds(200_000)) }
        )
        val morningSettings = settings(paceUpdatedEpochDay = today.toEpochDay() - 1)
        val settings = FakeSettingsRepository(morningSettings)
        val repository = repository(catalog, progress, settings)

        val morning = repository.openDay(morningSettings, now)
        assertEquals(listOf("vocab-1"), morning.input.neverSeenWords.map { it.id })

        progress.save(state("char-3", Skill.RECOGNITION, stability = 3.0, dueAt = now.plusSeconds(3 * 86_400)))
        progress.record(event("char-3", Skill.RECOGNITION))
        return repository to settings
    }

    /**
     * La révision réussie de ce matin fait repasser le seuil au caractère, et le mot qui
     * n'attendait que lui s'ouvrait aussitôt. La découverte ouvrant la séance, la reprise le
     * faisait surgir en tête, devant la carte qu'on avait quittée.
     */
    @Test
    fun `a word unlocked by a review this morning waits for tomorrow`() = runTest {
        val (repository, settings) = dayWithReviewThatUnlocksAWord()

        val resumed = repository.openDay(settings.current, now.plusSeconds(600))

        assertEquals(listOf("vocab-1"), resumed.input.neverSeenWords.map { it.id })
    }

    /** Un réglage changé dans la journée périme la liste : elle se refait sur ce qu'il dit. */
    @Test
    fun `a setting changed during the day recomputes its new words`() = runTest {
        val (repository, settings) = dayWithReviewThatUnlocksAWord()

        val resumed = repository.openDay(settings.current.copy(sentencesEnabled = true), now.plusSeconds(600))

        assertEquals(listOf("vocab-1", "vocab-2"), resumed.input.neverSeenWords.map { it.id })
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

    // --- Le rythme du jour ------------------------------------------------------------------------

    @Test
    fun `the pace is settled once a day, not once per opening`() = runTest {
        val catalog = FakeCatalogDao(characters = (1..30).map { char(it) })
        val yesterday = settings(charPace = 5, paceUpdatedEpochDay = today.toEpochDay() - 1)
        val settings = FakeSettingsRepository(yesterday)
        // Le retard écrase le budget : le rythme doit descendre, mais une fois seulement.
        val progress = FakeProgressDao(
            states = (1..30).map { state("char-$it", Skill.WRITING, dueAt = now.minusSeconds(86_400)) }
        )
        val repository = repository(catalog, progress, settings)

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

    /** La journée d'étude finit à 4 h et non à minuit (voir [fr.hanzicoach.domain.StudyDay]). */
    @Test
    fun `a card falling due after midnight still belongs to tonight`() = runTest {
        val afterMidnight = today.plusDays(1).atTime(LocalTime.of(1, 0)).atZone(zone).toInstant()
        val progress = FakeProgressDao(states = listOf(state("char-1", Skill.WRITING, dueAt = afterMidnight)))

        val plan = repository(progress = progress).openDay(settings(), now)

        assertTrue(plan.input.dayEnd.isAfter(afterMidnight))
    }

    /** Un réglage changé pendant que la journée se calculait n'est pas effacé quand elle s'enregistre. */
    @Test
    fun `settling the day keeps a setting written meanwhile`() = runTest {
        val catalog = FakeCatalogDao(characters = (1..30).map { char(it) })
        val opened = settings(charPace = 5, paceUpdatedEpochDay = today.toEpochDay() - 1)
        val settings = FakeSettingsRepository(opened)
        val repository = repository(catalog, FakeProgressDao(), settings)
        // Écrit après la lecture que la journée a faite, avant qu'elle n'écrive son rythme.
        settings.edit { it.copy(theme = ThemeMode.DARK) }

        repository.openDay(opened, now)

        assertEquals(ThemeMode.DARK, settings.current.theme)
        assertEquals(today.toEpochDay(), settings.current.paceUpdatedEpochDay)
    }
}
