package fr.hanzicoach.ui.triage

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterCell
import fr.hanzicoach.domain.CharacterRef
import fr.hanzicoach.domain.Claim
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.Declaration
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class TriageMark { UNKNOWN, RECOGNISED, WRITTEN }

data class TriageUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val cells: List<CharacterCell> = emptyList(),
    val strokeCounts: Map<String, Int> = emptyMap(),
    val marks: Map<String, TriageMark> = emptyMap(),
    val saving: Boolean = false
) {
    val recognisedCount: Int get() = marks.values.count { it != TriageMark.UNKNOWN }
    val writtenCount: Int get() = marks.values.count { it == TriageMark.WRITTEN }
}

class TriageViewModel(
    private val catalog: CatalogDao,
    private val recorder: ReviewRecorder,
    private val settingsRepository: SettingsRepository,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(TriageUiState())
    val state: StateFlow<TriageUiState> = _state.asStateFlow()

    init { selectLevel(1) }

    fun selectLevel(level: Int) {
        viewModelScope.launch {
            val cells = catalog.cellsForLevelOnce(level)
            val refs = catalog.refsOfLevel(level).associate { it.id to it.strokeCount }
            _state.update { it.copy(loading = false, level = level, cells = cells, strokeCounts = refs) }
        }
    }

    /** Un appui fait défiler inconnu → je le reconnais → je sais l'écrire → inconnu. */
    fun cycle(charId: String) = _state.update { current ->
        val next = when (current.marks[charId] ?: TriageMark.UNKNOWN) {
            TriageMark.UNKNOWN -> TriageMark.RECOGNISED
            TriageMark.RECOGNISED -> TriageMark.WRITTEN
            TriageMark.WRITTEN -> TriageMark.UNKNOWN
        }
        current.copy(marks = current.marks + (charId to next))
    }

    /**
     * Sur HSK 1, un ancien élève va surtout vouloir décocher les rares inconnus plutôt que
     * cocher deux cent quarante-cinq cases.
     */
    fun markAll(mark: TriageMark) = _state.update { current ->
        current.copy(marks = current.marks + current.cells.associate { it.id to mark })
    }

    fun finish(onDone: () -> Unit) {
        val current = _state.value
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            val declarations = current.marks.mapNotNull { (charId, mark) ->
                if (mark == TriageMark.UNKNOWN) return@mapNotNull null
                val cell = current.cells.firstOrNull { it.id == charId } ?: return@mapNotNull null
                Declaration(
                    CharacterRef(
                        charId, cell.level, cell.writeLevel, cell.introOrder,
                        current.strokeCounts[charId] ?: 8
                    ),
                    if (mark == TriageMark.WRITTEN) Claim.WRITTEN else Claim.RECOGNISED
                )
            }
            val settings = settingsRepository.settings.first()
            // L'étalement des déclarations se règle sur la séance que l'utilisateur a demandée,
            // et non sur une constante : c'est elle qui décide du nombre de vérifications qu'une
            // journée peut absorber, donc du rythme auquel il est honnête de les échelonner.
            recorder.applyTriage(
                declarations,
                Instant.now(),
                planner.verificationsPerSession(settings.sessionMinutes * 60)
            )
            // Seul le triage est marqué fait. `onboardingComplete` ne veut plus dire « la durée
            // est réglée » mais « l'installation est finie », et l'installation ne l'est pas
            // encore : reste l'écran de la durée, qui n'a de sens qu'ici, la charge restante
            // étant enfin connue. Le forcer à vrai — ce qu'il faisait, par prudence, du temps où
            // le triage était la dernière étape — sautait purement et simplement cet écran.
            settingsRepository.update(settings.copy(triageComplete = true))
            onDone()
        }
    }

    private fun MutableStateFlow<TriageUiState>.update(block: (TriageUiState) -> TriageUiState) {
        value = block(value)
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                TriageViewModel(container.catalog, container.recorder, container.settings)
            }
        }
    }
}
