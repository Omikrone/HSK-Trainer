package fr.hanzicoach.data

import fr.hanzicoach.data.progress.ExamResultEntity
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ReviewEventEntity
import fr.hanzicoach.domain.Claim
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.SessionSplit
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class ImportReport(val states: Int, val events: Int, val claims: Int, val exams: Int = 0)

/**
 * De quoi rendre un lot d'écritures atomique.
 *
 * La restauration vide quatre tables avant d'en réécrire quatre : interrompue au milieu, elle
 * laisserait une progression amputée de tout ce qui n'a pas encore été relu. C'est la seule chose
 * que ce dépôt demande à la base — il tenait jusqu'ici la `ProgressDatabase` entière pour cela
 * seul, ce qui le rendait impossible à éprouver sans Android alors que c'est le code qui protège
 * la seule donnée irremplaçable de l'application.
 */
fun interface Transactor {
    suspend fun inTransaction(block: suspend () -> Unit)
}

/**
 * Sauvegarde et restauration de la progression.
 *
 * Ne concerne que `progress.db` : le catalogue est une donnée de référence reconstruite depuis
 * l'asset, il n'a rien à faire dans une sauvegarde personnelle.
 */
class BackupRepository(
    private val transactor: Transactor,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository
) {
    suspend fun export(): ByteArray {
        val settings = settingsRepository.settings.first()
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put(
                "settings", JSONObject()
                    .put("targetLevel", settings.targetLevel)
                    .put("goalLevel", settings.goalLevel)
                    .put("goalEpochDay", settings.goalEpochDay)
                    .put("sessionMinutes", settings.sessionMinutes)
                    .put("dailyBlocks", settings.dailyBlocks)
                    .put("charPace", settings.charPace)
                    .put("sentencePace", settings.sentencePace)
                    .put("sentencesEnabled", settings.sentencesEnabled)
                    .put("intensity", settings.intensity.name)
                    .put("paceUpdatedEpochDay", settings.paceUpdatedEpochDay)
                    .put("retention", settings.retention)
                    .put("reminderEnabled", settings.reminderEnabled)
                    .put("reminderHour", settings.reminderHour)
                    .put("theme", settings.theme.name)
                    // Gardé pour qu'une version antérieure relise au moins le clair ou le sombre.
                    .put("darkTheme", settings.theme == ThemeMode.DARK)
                    .put("soundEnabled", settings.soundEnabled)
                    .put("triageComplete", settings.triageComplete)
            )
        root.put("states", JSONArray().also { array ->
            progress.listStates().forEach { s ->
                array.put(
                    JSONObject()
                        .put("itemId", s.itemId).put("itemType", s.itemType)
                        .put("skill", s.skill).put("level", s.level)
                        .put("stabilityDays", s.stabilityDays).put("difficulty", s.difficulty)
                        .put("due", s.dueEpochMillis).put("lapses", s.lapses)
                        .put("lastReview", s.lastReviewEpochMillis ?: JSONObject.NULL)
                )
            }
        })
        root.put("events", JSONArray().also { array ->
            progress.listEvents().forEach { e ->
                array.put(
                    JSONObject()
                        .put("itemId", e.itemId).put("itemType", e.itemType)
                        .put("skill", e.skill).put("phase", e.phase)
                        .put("rating", e.rating).put("success", e.success)
                        .put("duration", e.durationMillis).put("hints", e.hintsUsed)
                        .put("wrongStrokes", e.wrongStrokes).put("reviewedAt", e.reviewedAt)
                )
            }
        })
        root.put("claims", JSONArray().also { array ->
            progress.activeClaims().first().forEach { c ->
                array.put(
                    JSONObject().put("charId", c.charId).put("claim", c.claim)
                        .put("level", c.level).put("claimedAt", c.claimedAt)
                )
            }
        })
        root.put("exams", JSONArray().also { array ->
            progress.examResults().forEach { e ->
                array.put(
                    JSONObject().put("level", e.level).put("score", e.score)
                        .put("correct", e.correct).put("total", e.total)
                        .put("byPart", e.byPart).put("passed", e.passed)
                        .put("takenAt", e.takenAt)
                )
            }
        })
        return root.toString(2).toByteArray(Charsets.UTF_8)
    }

    /**
     * Relit une sauvegarde et remplace la progression par la sienne.
     *
     * [keepGoal] sert au seul cas de l'installation. L'import y remplace *tous* les réglages, y
     * compris l'objectif — or celui-ci vient d'être choisi à l'écran précédent, trente secondes
     * plus tôt : le laisser écraser reviendrait à perdre la seule chose que l'utilisateur ait
     * déclarée depuis le début, sans qu'il l'ait demandé. L'objectif du moment est donc réappliqué
     * par-dessus, et l'installation reprend à l'étape de la durée. Depuis l'onglet Progrès, au
     * contraire, l'import est une restauration complète et rend l'objectif sauvegardé : c'est
     * précisément ce qu'on lui demande là-bas.
     */
    suspend fun import(bytes: ByteArray, keepGoal: Boolean = false): ImportReport {
        require(bytes.size <= MAX_BACKUP_BYTES) { "Sauvegarde trop volumineuse" }
        val current = settingsRepository.settings.first()
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val version = root.getInt("schemaVersion")
        require(version in OLDEST_READABLE_VERSION..SCHEMA_VERSION) { "Version de sauvegarde incompatible" }

        // Un mot fondu dans un autre reprend son nom (voir [VocabularyMerges]) ; si les deux
        // avaient un état pour la même compétence, celui du mot conservé l'emporte.
        val states = root.getJSONArray("states").objects()
            .sortedBy { it.itemId() in VocabularyMerges.replacedBy }
            .map { row ->
                LearningStateEntity(
                    itemId = VocabularyMerges.current(row.itemId()), itemType = row.itemType(),
                    skill = row.named<Skill>("skill"),
                    level = row.getInt("level"), stabilityDays = row.getDouble("stabilityDays"),
                    difficulty = row.getDouble("difficulty"), dueEpochMillis = row.getLong("due"),
                    lapses = row.getInt("lapses"), lastReviewEpochMillis = row.optLongOrNull("lastReview")
                )
            }.distinctBy { it.itemId to it.skill }
        val events = root.getJSONArray("events").objects().map { row ->
            ReviewEventEntity(
                itemId = VocabularyMerges.current(row.itemId()), itemType = row.itemType(), skill = row.named<Skill>("skill"),
                phase = row.named<Phase>("phase"), rating = row.named<Rating>("rating"),
                success = row.getBoolean("success"), durationMillis = row.getLong("duration"),
                hintsUsed = row.getInt("hints"), wrongStrokes = row.optInt("wrongStrokes"),
                reviewedAt = row.getLong("reviewedAt")
            )
        }
        val claims = root.optJSONArray("claims").orEmptyArray().objects().map { row ->
            KnowledgeClaimEntity(
                charId = row.getString("charId"), claim = row.named<Claim>("claim"),
                level = row.getInt("level"), claimedAt = row.getLong("claimedAt")
            )
        }

        // Absent des sauvegardes antérieures au schéma 7, et c'est sans conséquence : n'avoir
        // passé aucun HSK blanc est un état parfaitement ordinaire.
        val exams = root.optJSONArray("exams").orEmptyArray().objects().map { row ->
            ExamResultEntity(
                level = row.getInt("level"), score = row.getInt("score"),
                correct = row.getInt("correct"), total = row.getInt("total"),
                byPart = row.optString("byPart", "{}"), passed = row.getBoolean("passed"),
                takenAt = row.getLong("takenAt")
            )
        }

        transactor.inTransaction {
            progress.clearEvents(); progress.clearStates(); progress.clearClaims(); progress.clearExams()
            progress.saveAll(states); progress.recordAll(events); progress.claimAll(claims)
            progress.recordExams(exams)
        }
        root.optJSONObject("settings")?.let { row ->
            settingsRepository.update(
                UserSettings(
                    targetLevel = row.optInt("targetLevel", 1).coerceIn(1, 6),
                    sessionMinutes = row.optInt("sessionMinutes", 15).coerceIn(5, 45),
                    // Une sauvegarde antérieure au découpage rend une séance d'une traite, ce
                    // qui est exactement ce qu'elle décrivait.
                    dailyBlocks = row.optInt("dailyBlocks", 1).coerceIn(1, SessionSplit.MAX_BLOCKS),
                    // Le quota de mots qu'écrivaient les sauvegardes antérieures est ignoré : le
                    // rythme du vocabulaire ne se règle plus, il se déduit de celui des
                    // caractères et de la composition du niveau.
                    //
                    // Les rythmes des sauvegardes antérieures, eux, sont lus : ce sont des
                    // nombres réglés à la main à l'époque, et ils font une bien meilleure valeur
                    // de départ pour la régulation que le défaut de l'application. Le zéro des
                    // phrases y voulait dire « pas de clavier chinois » : il devient
                    // l'interrupteur, pas un rythme nul.
                    charPace = row.optInt("charPace", row.optInt("newCharsPerDay", row.optInt("newPerDay", 5)))
                        .coerceIn(1, 30),
                    sentencePace = row.optInt("sentencePace", row.optInt("newSentencesPerDay", 6))
                        .coerceIn(1, 30),
                    sentencesEnabled = row.optBoolean(
                        "sentencesEnabled",
                        row.optInt("sentencePace", row.optInt("newSentencesPerDay", 6)) > 0
                    ),
                    intensity = intensityOf(row.optString("intensity")),
                    paceUpdatedEpochDay = row.optLong("paceUpdatedEpochDay", 0),
                    retention = row.optDouble("retention", .9).coerceIn(.7, .99),
                    reminderEnabled = row.optBoolean("reminderEnabled"),
                    reminderHour = row.optInt("reminderHour", 19).coerceIn(0, 23),
                    // Une sauvegarde d'avant le thème « Auto » ne connaît que l'interrupteur sombre.
                    theme = themeOf(row.optString("theme")) ?: when {
                        !row.has("darkTheme") -> ThemeMode.SYSTEM
                        row.optBoolean("darkTheme") -> ThemeMode.DARK
                        else -> ThemeMode.LIGHT
                    },
                    soundEnabled = row.optBoolean("soundEnabled", true),
                    // Pendant l'installation, l'import ne clôt pas l'installation : il reste
                    // l'étape de la durée, qui n'a de sens qu'une fois la progression connue.
                    onboardingComplete = !keepGoal,
                    // Une sauvegarde antérieure au schéma 6 ne dit pas si le triage a été fait.
                    // On le suppose : sans cela, restaurer une progression rouvrirait le triage
                    // initial, qui redemanderait ce que la sauvegarde vient justement de rendre.
                    triageComplete = row.optBoolean("triageComplete", true),
                    goalLevel = if (keepGoal) current.goalLevel else row.optInt("goalLevel", 0).coerceIn(0, 6),
                    goalEpochDay = if (keepGoal) current.goalEpochDay else row.optLong("goalEpochDay", 0)
                )
            )
        }
        return ImportReport(states.size, events.size, claims.size, exams.size)
    }

    /**
     * L'identifiant de l'objet révisé. Les sauvegardes de schéma 2 le nomment `charId` et ne
     * connaissent que des caractères : elles restent lisibles, relues comme telles.
     */
    private fun JSONObject.itemId(): String =
        if (has("itemId")) getString("itemId") else getString("charId")

    private fun JSONObject.itemType(): String =
        optString("itemType").ifEmpty { ItemType.CHARACTER.name }
            .also { require(it in ItemType.entries.map(ItemType::name)) { "Sauvegarde illisible : $it" } }

    /**
     * Une colonne qui se relira par `valueOf` : une valeur inconnue — fichier retouché, ou venu
     * d'une version plus récente — passait l'import, puis faisait planter l'application à chaque
     * ouverture. Elle refuse désormais le fichier, avant que rien n'ait été remplacé.
     */
    private inline fun <reified E : Enum<E>> JSONObject.named(key: String): String =
        getString(key).also { value ->
            require(enumValues<E>().any { it.name == value }) { "Sauvegarde illisible : $value" }
        }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray?.orEmptyArray() = this ?: JSONArray()
    private fun JSONObject.optLongOrNull(key: String) = if (isNull(key)) null else getLong(key)

    private companion object {
        /** Schéma 7 : la sauvegarde emporte l'objectif et les HSK blancs déjà passés. */
        const val SCHEMA_VERSION = 7

        /** Les sauvegardes antérieures à la séparation caractère/mot restent importables. */
        const val OLDEST_READABLE_VERSION = 2
        const val MAX_BACKUP_BYTES = 20_000_000
    }
}
