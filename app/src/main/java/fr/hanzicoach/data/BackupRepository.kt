package fr.hanzicoach.data

import androidx.room.withTransaction
import fr.hanzicoach.data.progress.KnowledgeClaimEntity
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.progress.ItemType
import fr.hanzicoach.data.progress.ProgressDatabase
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class ImportReport(val states: Int, val events: Int, val claims: Int)

/**
 * Sauvegarde et restauration de la progression.
 *
 * Ne concerne que `progress.db` : le catalogue est une donnée de référence reconstruite depuis
 * l'asset, il n'a rien à faire dans une sauvegarde personnelle.
 */
class BackupRepository(
    private val database: ProgressDatabase,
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
                    .put("sessionMinutes", settings.sessionMinutes)
                    .put("charPace", settings.charPace)
                    .put("sentencePace", settings.sentencePace)
                    .put("sentencesEnabled", settings.sentencesEnabled)
                    .put("intensity", settings.intensity.name)
                    .put("paceUpdatedEpochDay", settings.paceUpdatedEpochDay)
                    .put("retention", settings.retention)
                    .put("reminderEnabled", settings.reminderEnabled)
                    .put("reminderHour", settings.reminderHour)
                    .put("darkTheme", settings.darkTheme)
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
        return root.toString(2).toByteArray(Charsets.UTF_8)
    }

    suspend fun import(bytes: ByteArray): ImportReport {
        require(bytes.size <= MAX_BACKUP_BYTES) { "Sauvegarde trop volumineuse" }
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val version = root.getInt("schemaVersion")
        require(version in OLDEST_READABLE_VERSION..SCHEMA_VERSION) { "Version de sauvegarde incompatible" }

        val states = root.getJSONArray("states").objects().map { row ->
            LearningStateEntity(
                itemId = row.itemId(), itemType = row.itemType(), skill = row.getString("skill"),
                level = row.getInt("level"), stabilityDays = row.getDouble("stabilityDays"),
                difficulty = row.getDouble("difficulty"), dueEpochMillis = row.getLong("due"),
                lapses = row.getInt("lapses"), lastReviewEpochMillis = row.optLongOrNull("lastReview")
            )
        }
        val events = root.getJSONArray("events").objects().map { row ->
            fr.hanzicoach.data.progress.ReviewEventEntity(
                itemId = row.itemId(), itemType = row.itemType(), skill = row.getString("skill"),
                phase = row.getString("phase"), rating = row.getString("rating"),
                success = row.getBoolean("success"), durationMillis = row.getLong("duration"),
                hintsUsed = row.getInt("hints"), wrongStrokes = row.optInt("wrongStrokes"),
                reviewedAt = row.getLong("reviewedAt")
            )
        }
        val claims = root.optJSONArray("claims").orEmptyArray().objects().map { row ->
            KnowledgeClaimEntity(
                charId = row.getString("charId"), claim = row.getString("claim"),
                level = row.getInt("level"), claimedAt = row.getLong("claimedAt")
            )
        }

        database.withTransaction {
            progress.clearEvents(); progress.clearStates(); progress.clearClaims()
            progress.saveAll(states); progress.recordAll(events); progress.claimAll(claims)
        }
        root.optJSONObject("settings")?.let { row ->
            settingsRepository.update(
                UserSettings(
                    targetLevel = row.optInt("targetLevel", 1).coerceIn(1, 6),
                    sessionMinutes = row.optInt("sessionMinutes", 15).coerceIn(5, 45),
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
                    darkTheme = row.optBoolean("darkTheme"),
                    onboardingComplete = true,
                    // Une sauvegarde antérieure au schéma 6 ne dit pas si le triage a été fait.
                    // On le suppose : sans cela, restaurer une progression rouvrirait le triage
                    // initial, qui redemanderait ce que la sauvegarde vient justement de rendre.
                    triageComplete = row.optBoolean("triageComplete", true)
                )
            )
        }
        return ImportReport(states.size, events.size, claims.size)
    }

    /**
     * L'identifiant de l'objet révisé. Les sauvegardes de schéma 2 le nomment `charId` et ne
     * connaissent que des caractères : elles restent lisibles, relues comme telles.
     */
    private fun JSONObject.itemId(): String =
        if (has("itemId")) getString("itemId") else getString("charId")

    private fun JSONObject.itemType(): String =
        optString("itemType").ifEmpty { ItemType.CHARACTER.name }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray?.orEmptyArray() = this ?: JSONArray()
    private fun JSONObject.optLongOrNull(key: String) = if (isNull(key)) null else getLong(key)

    private companion object {
        /** Schéma 6 : la sauvegarde emporte l'état du triage initial. */
        const val SCHEMA_VERSION = 6

        /** Les sauvegardes antérieures à la séparation caractère/mot restent importables. */
        const val OLDEST_READABLE_VERSION = 2
        const val MAX_BACKUP_BYTES = 20_000_000
    }
}
