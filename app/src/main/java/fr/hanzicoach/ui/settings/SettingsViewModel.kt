package fr.hanzicoach.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.PaceExplanation
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.UserSettings
import fr.hanzicoach.domain.GoalOutlook
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

class SettingsViewModel(
    private val repository: SettingsRepository,
    private val learning: LearningRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings?> =
        repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Les rythmes du jour et les deux mesures qui les ont décidés, ou `null` tant qu'ils ne sont
     * pas connus.
     *
     * Plus aucun de ces nombres ne se règle ; tous se montrent. C'est la contrepartie exacte
     * d'avoir retiré le curseur : une régulation muette est indistinguable d'une panne, on voit
     * trois nouveautés là où on en voyait huit et rien ne dit si c'est voulu.
     *
     * Le calcul passe par `paceSnapshot`, qui n'enregistre rien : une écriture déclenchée par la
     * lecture du flux des réglages se rappellerait elle-même sans fin.
     */
    val pace: StateFlow<PaceExplanation?> = repository.settings
        .map { learning.paceSnapshot(it, Instant.now()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Ce que l'objectif exige aujourd'hui, relu comme le rythme : montré, jamais réglé. */
    val goal: StateFlow<GoalOutlook?> = repository.settings
        .map { learning.goalOutlook(it, Instant.now()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Relit avant d'écrire plutôt que de repartir de l'état affiché : deux réglages changés coup
     * sur coup partiraient sinon de la même copie, et le second effacerait le premier.
     */
    fun update(change: (UserSettings) -> UserSettings) {
        viewModelScope.launch { repository.update(change(repository.settings.first())) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                SettingsViewModel(container.settings, container.learning)
            }
        }
    }
}
