package fr.hanzicoach.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class ImportReport(val restoredStates: Int, val restoredEvents: Int, val ignoredIds: Set<String>)

@Singleton
class BackupRepository @Inject constructor(
    private val database: HanziDatabase,
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val settingsRepository: SettingsRepository
) {
    suspend fun export(): ByteArray {
        val settings = settingsRepository.settings.first()
        val root = JSONObject().put("schemaVersion", 1).put("settings", JSONObject()
            .put("targetLevel", settings.targetLevel).put("sessionMinutes", settings.sessionMinutes)
            .put("retention", settings.retention).put("reminderEnabled", settings.reminderEnabled)
            .put("reminderHour", settings.reminderHour).put("darkTheme", settings.darkTheme))
        root.put("states", JSONArray().also { array -> progress.listStates().forEach { state -> array.put(JSONObject()
            .put("itemId", state.itemId).put("skill", state.skill).put("stabilityDays", state.stabilityDays)
            .put("difficulty", state.difficulty).put("due", state.dueEpochMillis).put("lapses", state.lapses)
            .put("lastReview", state.lastReviewEpochMillis ?: JSONObject.NULL)) } })
        root.put("events", JSONArray().also { array -> progress.listEvents().forEach { event -> array.put(JSONObject()
            .put("itemId", event.itemId).put("skill", event.skill).put("exercise", event.exercise).put("answer", event.answer)
            .put("initialSuccess", event.initialSuccess).put("finalSuccess", event.finalSuccess).put("duration", event.durationMillis)
            .put("hints", event.hints).put("errorType", event.errorType ?: JSONObject.NULL).put("reviewedAt", event.reviewedAt)) } })
        return root.toString(2).toByteArray(Charsets.UTF_8)
    }

    suspend fun import(bytes: ByteArray): ImportReport {
        require(bytes.size <= 20_000_000) { "Sauvegarde trop volumineuse" }
        val root = JSONObject(bytes.toString(Charsets.UTF_8)); require(root.getInt("schemaVersion") == 1) { "Version de sauvegarde incompatible" }
        val installed = catalog.installedIds().toSet(); val ignored = mutableSetOf<String>()
        val states = root.getJSONArray("states").objects().mapNotNull { row ->
            val id = row.getString("itemId"); if (id !in installed) { ignored += id; null } else LearningStateEntity(id, row.getString("skill"), row.getDouble("stabilityDays"), row.getDouble("difficulty"), row.getLong("due"), row.getInt("lapses"), row.optLongOrNull("lastReview"))
        }
        val events = root.getJSONArray("events").objects().mapNotNull { row ->
            val id = row.getString("itemId"); if (id !in installed) { ignored += id; null } else ReviewEventEntity(itemId = id, skill = row.getString("skill"), exercise = row.getString("exercise"), answer = row.getString("answer"), initialSuccess = row.getBoolean("initialSuccess"), finalSuccess = row.getBoolean("finalSuccess"), durationMillis = row.getLong("duration"), hints = row.getInt("hints"), errorType = row.optString("errorType").ifBlank { null }, reviewedAt = row.getLong("reviewedAt"))
        }
        database.withTransaction { progress.clearEvents(); progress.clearStates(); progress.saveAll(states); progress.recordAll(events) }
        root.optJSONObject("settings")?.let { row -> settingsRepository.update(UserSettings(row.optInt("targetLevel", 1).coerceIn(1, 6), row.optInt("sessionMinutes", 15).coerceIn(5, 30), row.optDouble("retention", .9).coerceIn(.7, .99), row.optBoolean("reminderEnabled"), row.optInt("reminderHour", 19).coerceIn(0, 23), row.optBoolean("darkTheme"), true)) }
        return ImportReport(states.size, events.size, ignored)
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.optLongOrNull(key: String) = if (isNull(key)) null else getLong(key)
}
