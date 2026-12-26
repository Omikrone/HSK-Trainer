package fr.hanzicoach.data

import fr.hanzicoach.data.progress.ExamResultEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.Intensity
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La sauvegarde et sa relecture.
 *
 * C'est le seul filet de la progression : les deux bases se recréent sans façon — le catalogue
 * depuis l'asset, `progress.db` par migration destructive dès qu'une colonne bouge —, et ce
 * fichier JSON est tout ce qui sépare une mise à jour d'une remise à zéro. Il n'avait aucun test,
 * faute d'`org.json` dans les tests unitaires : `android.jar` n'en livre qu'un bouchon, dont
 * chaque méthode lève « not mocked ».
 *
 * Ce qui est vérifié ici tient en une phrase : ce qui sort revient, et ce qui a été écrit par une
 * version antérieure se relit encore.
 */
class BackupRepositoryTest {

    private fun state(
        id: String = "char-4f60",
        skill: String = "WRITING",
        itemType: String = "CHARACTER",
        stability: Double = 12.5,
        lastReview: Long? = 1_700_000_000_000
    ) = LearningStateEntity(
        itemId = id, itemType = itemType, skill = skill, level = 1,
        stabilityDays = stability, difficulty = 5.2, dueEpochMillis = 1_800_000_000_000,
        lapses = 2, lastReviewEpochMillis = lastReview
    )

    private fun event(id: String = "char-4f60", phase: String = "REVIEW") = ReviewEventEntity(
        itemId = id, itemType = "CHARACTER", skill = "WRITING", phase = phase,
        rating = "GOOD", success = true, durationMillis = 4200, hintsUsed = 0,
        wrongStrokes = 1, reviewedAt = 1_700_000_000_000
    )

    private fun claim(id: String = "char-597d") =
        KnowledgeClaimEntity(charId = id, claim = "RECOGNISED", level = 1, claimedAt = 1_699_000_000_000)

    private fun exam() = ExamResultEntity(
        level = 2, score = 180, correct = 24, total = 30,
        byPart = """{"READING":90}""", passed = true, takenAt = 1_700_500_000_000
    )

    private fun repository(
        dao: FakeProgressDao,
        settings: FakeSettingsRepository
    ) = BackupRepository(DirectTransactor, dao, settings)

    // --- Aller-retour --------------------------------------------------------------------------

    @Test
    fun `what is exported comes back identical`() = runTest {
        val source = FakeProgressDao(
            states = listOf(state(), state(id = "vocab-1", skill = "WORD_PRODUCTION", itemType = "WORD")),
            events = listOf(event(), event(id = "char-597d", phase = "VERIFICATION")),
            claims = listOf(claim()),
            exams = listOf(exam())
        )
        val bytes = repository(source, FakeSettingsRepository()).export()

        val target = FakeProgressDao()
        val report = repository(target, FakeSettingsRepository()).import(bytes)

        assertEquals(ImportReport(states = 2, events = 2, claims = 1, exams = 1), report)
        assertEquals(source.listStates(), target.listStates())
        assertEquals(source.listEvents(), target.listEvents())
        assertEquals(source.activeClaimsOnce(), target.activeClaimsOnce())
        assertEquals(source.examResults(), target.examResults())
    }

    @Test
    fun `the settings come back with the progression`() = runTest {
        val saved = UserSettings(
            targetLevel = 3, sessionMinutes = 25, dailyBlocks = 2, charPace = 9,
            sentencePace = 4, sentencesEnabled = false, intensity = Intensity.SOUTENU,
            paceUpdatedEpochDay = 20_100, retention = .95, reminderEnabled = true,
            reminderHour = 7, theme = ThemeMode.DARK, soundEnabled = false, triageComplete = true,
            goalLevel = 4, goalEpochDay = 20_500
        )
        val bytes = repository(FakeProgressDao(), FakeSettingsRepository(saved)).export()

        val settings = FakeSettingsRepository()
        repository(FakeProgressDao(), settings).import(bytes)

        // `onboardingComplete` n'est pas sauvegardé : une restauration depuis l'onglet Progrès
        // clôt l'installation, qui est de toute façon déjà finie là où l'on peut la demander.
        assertEquals(saved.copy(onboardingComplete = true), settings.current)
    }

    @Test
    fun `a restore replaces the progression instead of adding to it`() = runTest {
        val bytes = repository(
            FakeProgressDao(states = listOf(state(id = "char-4f60"))),
            FakeSettingsRepository()
        ).export()

        val target = FakeProgressDao(
            states = listOf(state(id = "char-ffff")),
            events = listOf(event(id = "char-ffff")),
            claims = listOf(claim(id = "char-ffff")),
            exams = listOf(exam())
        )
        repository(target, FakeSettingsRepository()).import(bytes)

        assertEquals(listOf("char-4f60"), target.listStates().map { it.itemId })
        assertTrue(target.listEvents().isEmpty())
        assertTrue(target.activeClaimsOnce().isEmpty())
        assertTrue(target.examResults().isEmpty())
    }

    @Test
    fun `a state that has never been reviewed keeps its absent last review`() = runTest {
        val source = FakeProgressDao(states = listOf(state(lastReview = null)))
        val bytes = repository(source, FakeSettingsRepository()).export()

        val target = FakeProgressDao()
        repository(target, FakeSettingsRepository()).import(bytes)

        assertEquals(null, target.listStates().single().lastReviewEpochMillis)
    }

    @Test
    fun `a revoked claim is not carried over`() = runTest {
        // L'export ne lit que les déclarations actives : une déclaration infirmée a renvoyé son
        // caractère en découverte, la rendre la ferait revenir en vérification.
        val source = FakeProgressDao(claims = listOf(claim()))
        source.revokeClaim("char-597d", now = 1_700_000_000_000)
        val bytes = repository(source, FakeSettingsRepository()).export()

        assertEquals(0, JSONObject(String(bytes)).getJSONArray("claims").length())
    }

    // --- Compatibilité descendante --------------------------------------------------------------

    private fun legacy(version: Int, body: String) =
        """{"schemaVersion": $version, $body}""".toByteArray()

    @Test
    fun `a schema 2 backup naming its characters charId is still readable`() = runTest {
        // Le schéma 2 précède la séparation caractère/mot : pas d'`itemType`, et `charId` au lieu
        // d'`itemId`. Ces sauvegardes doivent rester lisibles — c'est tout ce qui reste à qui n'a
        // pas rouvert l'application depuis.
        val bytes = legacy(
            2,
            """"states": [{"charId": "char-4f60", "skill": "WRITING", "level": 1,
                          "stabilityDays": 3.0, "difficulty": 5.0, "due": 100, "lapses": 0,
                          "lastReview": null}],
                "events": [{"charId": "char-4f60", "skill": "WRITING", "phase": "REVIEW",
                            "rating": "GOOD", "success": true, "duration": 1000, "hints": 0,
                            "reviewedAt": 50}]"""
        )
        val dao = FakeProgressDao()
        val report = repository(dao, FakeSettingsRepository()).import(bytes)

        assertEquals(ImportReport(states = 1, events = 1, claims = 0, exams = 0), report)
        assertEquals("CHARACTER", dao.listStates().single().itemType)
        assertEquals("char-4f60", dao.listEvents().single().itemId)
        // `wrongStrokes` n'existait pas : son absence vaut zéro, pas un plantage.
        assertEquals(0, dao.listEvents().single().wrongStrokes)
    }

    @Test
    fun `a backup made before the mock exams carries none, and that is an ordinary state`() = runTest {
        val bytes = legacy(6, """"states": [], "events": []""")
        val report = repository(FakeProgressDao(), FakeSettingsRepository()).import(bytes)
        assertEquals(0, report.exams)
        assertEquals(0, report.claims)
    }

    @Test
    fun `an old zero sentence pace becomes the switch, not a pace of zero`() = runTest {
        // Zéro y voulait dire « je n'ai pas de clavier chinois ». Relu comme un rythme, il
        // désactivait les phrases sans que rien ne permette de les rallumer.
        val bytes = legacy(
            6,
            """"states": [], "events": [], "settings": {"newSentencesPerDay": 0}"""
        )
        val settings = FakeSettingsRepository()
        repository(FakeProgressDao(), settings).import(bytes)

        assertEquals(false, settings.current.sentencesEnabled)
        assertEquals(1, settings.current.sentencePace)
    }

    @Test
    fun `a backup that predates the triage flag is taken as having been triaged`() = runTest {
        // Sans cela, restaurer une progression rouvrait le triage initial, qui redemanderait ce
        // que la sauvegarde vient justement de rendre.
        val bytes = legacy(5, """"states": [], "events": [], "settings": {}""")
        val settings = FakeSettingsRepository()
        repository(FakeProgressDao(), settings).import(bytes)
        assertTrue(settings.current.triageComplete)
    }

    @Test
    fun `the old hand-set pace is kept as the regulator's starting point`() = runTest {
        // Repartir du défaut ramènerait à cinq quelqu'un qui avait délibérément réglé douze, et la
        // remontée d'un cran par jour prendrait une semaine.
        val bytes = legacy(
            6,
            """"states": [], "events": [], "settings": {"newCharsPerDay": 12}"""
        )
        val settings = FakeSettingsRepository()
        repository(FakeProgressDao(), settings).import(bytes)
        assertEquals(12, settings.current.charPace)
    }

    @Test
    fun `an out of range setting is brought back inside its bounds`() = runTest {
        val bytes = legacy(
            7,
            """"states": [], "events": [],
                "settings": {"sessionMinutes": 900, "retention": 2.0, "reminderHour": 99,
                             "targetLevel": 42, "goalLevel": 42}"""
        )
        val settings = FakeSettingsRepository()
        repository(FakeProgressDao(), settings).import(bytes)

        assertEquals(45, settings.current.sessionMinutes)
        assertEquals(.99, settings.current.retention, 1e-9)
        assertEquals(23, settings.current.reminderHour)
        assertEquals(6, settings.current.targetLevel)
        assertEquals(6, settings.current.goalLevel)
    }

    /** L'ancien interrupteur sombre garde son choix ; sans lui, le thème suit le téléphone. */
    @Test
    fun `an old dark switch becomes a theme`() = runTest {
        val dark = FakeSettingsRepository()
        repository(FakeProgressDao(), dark)
            .import(legacy(7, """"states": [], "events": [], "settings": {"darkTheme": true}"""))
        assertEquals(ThemeMode.DARK, dark.current.theme)

        val light = FakeSettingsRepository()
        repository(FakeProgressDao(), light)
            .import(legacy(7, """"states": [], "events": [], "settings": {"darkTheme": false}"""))
        assertEquals(ThemeMode.LIGHT, light.current.theme)

        val unknown = FakeSettingsRepository()
        repository(FakeProgressDao(), unknown)
            .import(legacy(7, """"states": [], "events": [], "settings": {}"""))
        assertEquals(ThemeMode.SYSTEM, unknown.current.theme)
        assertTrue(unknown.current.soundEnabled)
    }

    // --- L'objectif pendant l'installation --------------------------------------------------

    @Test
    fun `during onboarding the goal just chosen survives the import`() = runTest {
        val bytes = repository(
            FakeProgressDao(),
            FakeSettingsRepository(UserSettings(goalLevel = 2, goalEpochDay = 20_000))
        ).export()

        val settings = FakeSettingsRepository(UserSettings(goalLevel = 5, goalEpochDay = 21_000))
        repository(FakeProgressDao(), settings).import(bytes, keepGoal = true)

        assertEquals(5, settings.current.goalLevel)
        assertEquals(21_000, settings.current.goalEpochDay)
        // L'installation n'est pas close : il reste l'étape de la durée, qui n'a de sens qu'une
        // fois la progression connue.
        assertEquals(false, settings.current.onboardingComplete)
    }

    @Test
    fun `from the progress tab the import restores the saved goal`() = runTest {
        val bytes = repository(
            FakeProgressDao(),
            FakeSettingsRepository(UserSettings(goalLevel = 2, goalEpochDay = 20_000))
        ).export()

        val settings = FakeSettingsRepository(UserSettings(goalLevel = 5, goalEpochDay = 21_000))
        repository(FakeProgressDao(), settings).import(bytes)

        assertEquals(2, settings.current.goalLevel)
        assertEquals(20_000, settings.current.goalEpochDay)
        assertTrue(settings.current.onboardingComplete)
    }

    // --- Refus ------------------------------------------------------------------------------

    @Test
    fun `a backup from a later version is refused rather than half read`() = runTest {
        val dao = FakeProgressDao(states = listOf(state()))
        val failure = runCatching {
            repository(dao, FakeSettingsRepository()).import(legacy(99, """"states": [], "events": []"""))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        // Rien n'a été effacé : le refus tombe avant la moindre écriture.
        assertEquals(1, dao.listStates().size)
    }

    @Test
    fun `a backup older than the oldest readable one is refused`() = runTest {
        val failure = runCatching {
            repository(FakeProgressDao(), FakeSettingsRepository())
                .import(legacy(1, """"states": [], "events": []"""))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `an oversized payload is refused before it is even parsed`() = runTest {
        val failure = runCatching {
            repository(FakeProgressDao(), FakeSettingsRepository())
                .import(ByteArray(20_000_001))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `a malformed payload leaves the progression untouched`() = runTest {
        val dao = FakeProgressDao(states = listOf(state()), events = listOf(event()))
        runCatching {
            repository(dao, FakeSettingsRepository()).import("pas du JSON".toByteArray())
        }
        assertEquals(1, dao.listStates().size)
        assertEquals(1, dao.listEvents().size)
    }

    /**
     * Une valeur que l'application ne sait pas relire passait l'import, puis faisait planter
     * chaque ouverture : il ne restait qu'à effacer les données.
     */
    @Test
    fun `a backup naming an unknown skill is refused before anything is replaced`() = runTest {
        val dao = FakeProgressDao(states = listOf(state()))
        val failure = runCatching {
            repository(dao, FakeSettingsRepository()).import(
                legacy(
                    7,
                    """"states": [{"itemId": "char-1", "itemType": "CHARACTER", "skill": "SPEAKING",
                                  "level": 1, "stabilityDays": 3.0, "difficulty": 5.0, "due": 100,
                                  "lapses": 0, "lastReview": null}],
                        "events": []"""
                )
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(1, dao.listStates().size)
    }

    /** Une sauvegarde d'avant la fusion des doublons rend leur progression au mot conservé. */
    @Test
    fun `a word merged into another comes back under the kept one`() = runTest {
        val dao = FakeProgressDao()
        repository(dao, FakeSettingsRepository()).import(
            legacy(
                7,
                """"states": [{"itemId": "vocab-hsk-2040", "itemType": "WORD", "skill": "RECOGNITION",
                              "level": 5, "stabilityDays": 3.0, "difficulty": 5.0, "due": 100,
                              "lapses": 0, "lastReview": null},
                             {"itemId": "vocab-hsk-10", "itemType": "WORD", "skill": "RECOGNITION",
                              "level": 1, "stabilityDays": 9.0, "difficulty": 5.0, "due": 100,
                              "lapses": 0, "lastReview": null}],
                    "events": [{"itemId": "vocab-hsk-2040", "itemType": "WORD", "skill": "RECOGNITION",
                                "phase": "REVIEW", "rating": "GOOD", "success": true, "duration": 1000,
                                "hints": 0, "reviewedAt": 50}]"""
            )
        )

        val state = dao.listStates().single()
        assertEquals("vocab-hsk-10", state.itemId)
        assertEquals(9.0, state.stabilityDays, 1e-9)
        assertEquals("vocab-hsk-10", dao.listEvents().single().itemId)
    }
}
