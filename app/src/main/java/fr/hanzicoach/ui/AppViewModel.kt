package fr.hanzicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import fr.hanzicoach.data.*
import fr.hanzicoach.domain.*
import fr.hanzicoach.reminder.ReminderScheduler
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant

data class AppUiState(
    val loading: Boolean = true,
    val settings: UserSettings = UserSettings(),
    val characters: List<CharacterSummary> = emptyList(),
    val vocabulary: List<VocabularyEntity> = emptyList(),
    val states: List<LearningStateEntity> = emptyList(),
    val recent: List<ReviewEventEntity> = emptyList(),
    val due: Int = 0,
    val difficult: Int = 0,
    val backupMessage: String? = null
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppViewModel(
    private val savedState: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val progress: ProgressRepository,
    private val statistics: StatisticsRepository,
    private val sessions: SessionRepository,
    private val settingsRepository: SettingsRepository,
    private val reminderScheduler: ReminderScheduler,
    private val backupRepository: BackupRepository,
    private val catalogBootstrap: CatalogBootstrap
) : ViewModel() {
    private data class SessionFilter(val level: Int? = null, val skill: Skill? = null, val difficultOnly: Boolean = false, val itemIds: Set<String>? = null)
    private var sessionFilter: SessionFilter? = null
    private val now = System.currentTimeMillis()
    private val backupMessage = MutableStateFlow<String?>(null)
    val sessionIndex = savedState.getStateFlow(SESSION_INDEX, 0)
    val state: StateFlow<AppUiState> = settingsRepository.settings.flatMapLatest { settings ->
        combine(catalog.characters(6), catalog.vocabulary(6), progress.states(), progress.events(), statistics.dueCount(now), statistics.difficultCount(), backupMessage) { values ->
            @Suppress("UNCHECKED_CAST")
            AppUiState(false, settings, values[0] as List<CharacterSummary>, values[1] as List<VocabularyEntity>, values[2] as List<LearningStateEntity>, values[3] as List<ReviewEventEntity>, values[4] as Int, values[5] as Int, values[6] as String?)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    init { viewModelScope.launch { catalogBootstrap.install() } }

    fun character(id: String) = catalog.character(id)

    fun saveSettings(value: UserSettings) = viewModelScope.launch {
        settingsRepository.update(value)
        reminderScheduler.schedule(value.reminderEnabled, value.reminderHour)
    }

    suspend fun exportBackup(): ByteArray = backupRepository.export()
    fun importBackup(bytes: ByteArray) = viewModelScope.launch {
        backupMessage.value = runCatching { backupRepository.import(bytes) }.fold(
            { "${it.restoredStates} états et ${it.restoredEvents} événements restaurés${if (it.ignoredIds.isEmpty()) "" else ", ${it.ignoredIds.size} identifiants ignorés"}" },
            { "Import refusé : ${it.message ?: "fichier invalide"}" })
    }
    fun backupMessageShown() { backupMessage.value = null }

    fun mark(itemId: String, skill: Skill, status: ManualStatus) = viewModelScope.launch {
        when (status) {
            ManualStatus.NOT_STUDIED -> progress.deleteState(itemId, skill.name)
            ManualStatus.REVIEW -> progress.save(LearningStateEntity(itemId, skill.name, .2, 7.0, System.currentTimeMillis(), 1, null))
            ManualStatus.KNOWN -> progress.save(LearningStateEntity(itemId, skill.name, 180.0, 2.0, System.currentTimeMillis() + 90L * 86_400_000, 0, System.currentTimeMillis()))
        }
    }

    fun recordWriting(itemId: String, success: Boolean, elapsedMillis: Long, hints: Int, error: String?) {
        val question = SessionQuestion(LearningItem(itemId, 1, LearningItem.Kind.CHARACTER), Skill.CHARACTER_WRITING, SelectionOrigin.DIFFICULT)
        viewModelScope.launch {
            val now = Instant.now(); val existing = state.value.states.firstOrNull { it.itemId == itemId && it.skill == Skill.CHARACTER_WRITING.name }
            val domain = existing?.let { LearningState(it.itemId, Skill.CHARACTER_WRITING, it.stabilityDays, it.difficulty, Instant.ofEpochMilli(it.dueEpochMillis), it.lapses, it.lastReviewEpochMillis?.let(Instant::ofEpochMilli)) } ?: LearningState(itemId, Skill.CHARACTER_WRITING)
            val next = FsrsScheduler().review(domain, if (success && hints == 0) Rating.GOOD else if (success) Rating.HARD else Rating.AGAIN, now, state.value.settings.retention)
            progress.save(LearningStateEntity(next.itemId, next.skill.name, next.stabilityDays, next.difficulty, next.dueAt.toEpochMilli(), next.lapses, next.lastReviewAt?.toEpochMilli()))
            progress.record(ReviewEventEntity(itemId = itemId, skill = question.skill.name, exercise = "CHARACTER_DRAWING", answer = "${if (success) "accepted" else "rejected"}:$error", initialSuccess = success, finalSuccess = success, durationMillis = elapsedMillis, hints = hints, errorType = error, reviewedAt = now.toEpochMilli()))
        }
    }

    fun plan(): SessionPlan {
        val ui = state.value
        restoredPlan(ui)?.let { return it }
        val filter = sessionFilter
        var items = ui.characters.map { LearningItem(it.id, it.level, LearningItem.Kind.CHARACTER) } + ui.vocabulary.map { LearningItem(it.id, it.level, LearningItem.Kind.VOCABULARY, it.componentIds.split(',').filter(String::isNotBlank), it.verifiedExamplesJson != "[]") }
        val states = ui.states.map { LearningState(it.itemId, Skill.valueOf(it.skill), it.stabilityDays, it.difficulty, Instant.ofEpochMilli(it.dueEpochMillis), it.lapses, it.lastReviewEpochMillis?.let(Instant::ofEpochMilli)) }
        if (filter == null) items = items.filter { it.level <= ui.settings.targetLevel }
        filter?.level?.let { selected -> items = items.filter { it.level == selected } }
        filter?.itemIds?.let { selected -> items = items.filter { it.id in selected } }
        if (filter?.difficultOnly == true) { val difficultIds = states.filter { it.lapses >= 2 || it.difficulty >= 7 }.map { it.itemId }.toSet(); items = items.filter { it.id in difficultIds } }
        filter?.skill?.let { skill -> items = items.filter { if (skill.name.startsWith("CHARACTER")) it.kind == LearningItem.Kind.CHARACTER else it.kind == LearningItem.Kind.VOCABULARY } }
        if (filter != null) items = items.map { it.copy(components = emptyList()) }
        val recentCutoff = System.currentTimeMillis() - 14L * 86_400_000
        val failures = ui.recent.filter { !it.finalSuccess && it.reviewedAt >= recentCutoff }.groupingBy { it.itemId to Skill.valueOf(it.skill) }.eachCount()
        val plan = sessions.compose(items, states, ui.settings.sessionMinutes, Instant.now(), failures)
        val selected = if (filter?.skill == null) plan else plan.copy(questions = plan.questions.filter { it.skill == filter.skill })
        savedState[SESSION_IDS] = ArrayList(selected.questions.map { it.item.id })
        savedState[SESSION_SKILLS] = ArrayList(selected.questions.map { it.skill.name })
        savedState[SESSION_ORIGINS] = ArrayList(selected.questions.map { it.origin.name })
        savedState[SESSION_DURATION] = selected.targetMinutes
        savedState[SESSION_INDEX] = 0
        return selected
    }

    fun prepareTargetedSession(level: Int? = null, skill: Skill? = null, difficultOnly: Boolean = false) { clearSession(); sessionFilter = SessionFilter(level, skill, difficultOnly) }
    fun prepareItemsSession(itemIds: Set<String>) { clearSession(); sessionFilter = SessionFilter(itemIds = itemIds) }
    fun prepareDailySession() { clearSession(); sessionFilter = null }
    fun advanceSession() { savedState[SESSION_INDEX] = sessionIndex.value + 1 }
    fun finishSession() = clearSession()

    private fun restoredPlan(ui: AppUiState): SessionPlan? {
        val ids = savedState.get<ArrayList<String>>(SESSION_IDS) ?: return null
        val skills = savedState.get<ArrayList<String>>(SESSION_SKILLS) ?: return null
        val origins = savedState.get<ArrayList<String>>(SESSION_ORIGINS) ?: return null
        if (ids.size != skills.size || ids.size != origins.size) return null
        val items = (ui.characters.map { LearningItem(it.id, it.level, LearningItem.Kind.CHARACTER) } +
            ui.vocabulary.map { LearningItem(it.id, it.level, LearningItem.Kind.VOCABULARY, it.componentIds.split(',').filter(String::isNotBlank), it.verifiedExamplesJson != "[]") }).associateBy { it.id }
        val questions = ids.indices.mapNotNull { index -> items[ids[index]]?.let { SessionQuestion(it, Skill.valueOf(skills[index]), SelectionOrigin.valueOf(origins[index])) } }
        return SessionPlan(savedState[SESSION_DURATION] ?: ui.settings.sessionMinutes, questions)
    }

    private fun clearSession() {
        listOf(SESSION_IDS, SESSION_SKILLS, SESSION_ORIGINS, SESSION_DURATION, SESSION_INDEX).forEach { savedState.remove<Any>(it) }
    }

    fun answer(question: SessionQuestion, success: Boolean, answer: String, elapsedMillis: Long, corrected: Boolean = false, hints: Int = 0) = viewModelScope.launch {
        val now = Instant.now(); val ui = state.value
        val existing = ui.states.firstOrNull { it.itemId == question.item.id && it.skill == question.skill.name }
        val domain = existing?.let { LearningState(it.itemId, question.skill, it.stabilityDays, it.difficulty, Instant.ofEpochMilli(it.dueEpochMillis), it.lapses, it.lastReviewEpochMillis?.let(Instant::ofEpochMilli)) } ?: LearningState(question.item.id, question.skill)
        val rating = if (!success && !corrected) Rating.AGAIN else if (hints > 0) Rating.HARD else Rating.GOOD
        val next = FsrsScheduler().review(domain, rating, now, ui.settings.retention)
        progress.save(LearningStateEntity(next.itemId, next.skill.name, next.stabilityDays, next.difficulty, next.dueAt.toEpochMilli(), next.lapses, next.lastReviewAt?.toEpochMilli()))
        progress.record(ReviewEventEntity(itemId = question.item.id, skill = question.skill.name, exercise = "DAILY_SESSION", answer = answer, initialSuccess = success, finalSuccess = success || corrected, durationMillis = elapsedMillis, hints = hints, errorType = if (success) null else "ANSWER", reviewedAt = now.toEpochMilli()))
    }

    companion object {
        /** Fabrique le ViewModel depuis le conteneur de l'application (plus de Hilt). */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                AppViewModel(
                    createSavedStateHandle(),
                    container.catalog,
                    container.progress,
                    container.statistics,
                    container.sessions,
                    container.settings,
                    container.reminders,
                    container.backup,
                    container.catalogBootstrap
                )
            }
        }

        private const val SESSION_IDS = "active_session_ids"
        private const val SESSION_SKILLS = "active_session_skills"
        private const val SESSION_ORIGINS = "active_session_origins"
        private const val SESSION_DURATION = "active_session_duration"
        private const val SESSION_INDEX = "active_session_index"
    }
}

enum class ManualStatus { KNOWN, REVIEW, NOT_STUDIED }
