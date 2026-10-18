package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.LevelProgression
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

data class GoalUiState(
    val level: Int = LevelProgression.FIRST_LEVEL,
    /**
     * La date par défaut dès la première image : à zéro, l'écran affichait « 1 janvier 1970 » et
     * « Dans -20 000 jours » le temps de relire les réglages.
     */
    val epochDay: Long = LocalDate.now().plusMonths(3).toEpochDay(),
    val remainingChars: Int = 0,
    val remainingWords: Int = 0,
    val measuring: Boolean = true,
    val saving: Boolean = false
)

class GoalViewModel(
    private val progression: ProgressionRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(GoalUiState())
    val state: StateFlow<GoalUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val level = settings.goalLevel.takeIf { it > 0 } ?: LevelProgression.FIRST_LEVEL
            val date = settings.goalEpochDay.takeIf { it > 0 }
                ?: LocalDate.now().plusMonths(3).toEpochDay()
            _state.value = _state.value.copy(level = level, epochDay = date)
            measure(level)
        }
    }

    fun selectLevel(level: Int) {
        _state.value = _state.value.copy(level = level, measuring = true)
        viewModelScope.launch { measure(level) }
    }

    fun selectDate(epochDay: Long) {
        _state.value = _state.value.copy(epochDay = epochDay)
    }

    /**
     * Le poids du programme visé, relu à chaque changement de niveau.
     *
     * C'est bien ce qui **reste** et non le programme entier : au premier démarrage les deux se
     * confondent, mais l'écran sert aussi à changer d'objectif en cours de route, et annoncer
     * alors 246 caractères à qui en a déjà validé 200 lui ferait choisir une date absurde.
     */
    private suspend fun measure(level: Int) {
        val workload = progression.goalWorkload(level)
        _state.value = _state.value.copy(
            remainingChars = workload.remainingChars,
            remainingWords = workload.remainingWords,
            measuring = false
        )
    }

    /**
     * Enregistre l'objectif, sans toucher à la durée de séance : elle se décide à l'écran
     * suivant, quand le triage aura dit ce que l'utilisateur sait déjà.
     */
    fun save(onSaved: () -> Unit) {
        val current = _state.value
        if (current.saving) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            settingsRepository.edit { settings ->
                settings.copy(
                    targetLevel = settings.targetLevel.coerceAtLeast(LevelProgression.FIRST_LEVEL),
                    goalLevel = current.level,
                    goalEpochDay = current.epochDay
                )
            }
            onSaved()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                GoalViewModel(container.progression, container.settings)
            }
        }
    }
}
