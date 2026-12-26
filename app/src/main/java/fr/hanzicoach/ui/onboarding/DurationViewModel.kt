package fr.hanzicoach.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.domain.GoalWorkload
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class DurationUiState(
    val loading: Boolean = true,
    val goalLevel: Int = 1,
    val goalEpochDay: Long = 0,
    val daysLeft: Int = 0,
    val workload: GoalWorkload? = null,
    val recommended: Int = GoalPlanner.MIN_MINUTES,
    val chosen: Int = GoalPlanner.MIN_MINUTES,
    /** Faux quand même une séance au maximum ne tient pas la date. */
    val reachable: Boolean = true,
    /** La première date tenable si l'on accepte une séance au maximum. */
    val earliestEpochDay: Long = 0,
    val saving: Boolean = false
) {
    /**
     * Le rythme de découverte qu'implique la durée retenue.
     *
     * Compté sur ce qui reste à **introduire**, et non sur ce qui reste à valider : ce sont des
     * nouveautés par jour, et ce qui est déjà commencé n'en consomme aucune.
     */
    val charsPerDay: Int
        get() = workload?.let {
            val days = GoalPlanner.daysNeeded(it, chosen * 60).coerceAtLeast(1)
            (it.toDiscoverChars + days - 1) / days
        } ?: 0

    val wordsPerDay: Int
        get() = workload?.let {
            val days = GoalPlanner.daysNeeded(it, chosen * 60).coerceAtLeast(1)
            (it.toDiscoverWords + days - 1) / days
        } ?: 0
}

class DurationViewModel(
    private val progression: ProgressionRepository,
    private val settingsRepository: SettingsRepository,
    private val recorder: ReviewRecorder,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(DurationUiState())
    val state: StateFlow<DurationUiState> = _state.asStateFlow()

    init { load() }

    private fun load() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val today = LocalDate.now().toEpochDay()
            val workload = progression.goalWorkload(settings.goalLevel)
            val daysLeft = (settings.goalEpochDay - today).coerceAtLeast(0).toInt()
            val recommended = GoalPlanner.recommendedMinutes(workload, daysLeft)
            val required = GoalPlanner.daysNeeded(workload, GoalPlanner.MAX_MINUTES * 60)
            _state.value = DurationUiState(
                loading = false,
                goalLevel = settings.goalLevel,
                goalEpochDay = settings.goalEpochDay,
                daysLeft = daysLeft,
                workload = workload,
                recommended = recommended,
                chosen = recommended,
                reachable = today + required <= settings.goalEpochDay,
                earliestEpochDay = today + required
            )
        }
    }

    fun choose(minutes: Int) {
        _state.value = _state.value.copy(chosen = minutes)
    }

    /** Repousse la date à la première qui soit tenable, et recalcule tout à partir d'elle. */
    fun postpone() {
        val target = _state.value.earliestEpochDay
        viewModelScope.launch {
            settingsRepository.edit { it.copy(goalEpochDay = target) }
            load()
        }
    }

    /**
     * Dernier écrit de l'installation : la durée, et le drapeau qui la clôt.
     *
     * L'ordre compte. Les vérifications du triage, étalées juste avant sur la durée par défaut,
     * sont d'abord réparties sur la durée retenue, pour que la première séance les trouve en
     * place. [onSaved] demande ensuite cette séance, avant que le drapeau ne tombe : l'écran qui
     * suit l'installation est alors la séance elle-même, sans passage éclair par « Aujourd'hui ».
     *
     * Le découpage de la séance en plusieurs fois n'est plus demandé (une séance par jour,
     * prolongeable par « Encore 5 min ») : il garde sa valeur enregistrée, une seule séance pour
     * une installation neuve. `onboardingComplete` ne veut plus dire « la durée est réglée » mais
     * « l'installation est finie » — c'est son dernier écran dans les deux cas, et c'est ce qui a
     * évité d'ajouter un quatrième drapeau pour une étape de plus.
     */
    fun save(onSaved: () -> Unit) {
        val current = _state.value
        if (current.saving) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            recorder.spreadClaims(planner.verificationsPerSession(current.chosen * 60), Instant.now())
            onSaved()
            settingsRepository.edit {
                it.copy(sessionMinutes = current.chosen, onboardingComplete = true)
            }
        }
    }

    /**
     * Remet l'écran à neuf quand il revient après un enregistrement.
     *
     * Le modèle vit aussi longtemps que l'activité, et un import lancé depuis le triage ramène ici
     * une fois l'installation finie. Sans cela, l'écran resterait sur l'enregistrement déjà fait :
     * chiffres d'avant l'import, et « Commencer » éteint, sans retour possible.
     */
    fun reopen() {
        if (!_state.value.saving) return
        _state.value = DurationUiState()
        load()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                DurationViewModel(container.progression, container.settings, container.recorder)
            }
        }
    }
}
