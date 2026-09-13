package fr.hanzicoach.ui.progress

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ExamRecord
import fr.hanzicoach.data.ExamRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.toDomain
import fr.hanzicoach.domain.DayLoad
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ProgressReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

data class ProgressUiState(
    val loading: Boolean = true,
    val mastered: Int = 0,
    val learning: Int = 0,
    val struggling: Int = 0,
    val streakDays: Int = 0,
    val minutesStudied: Int = 0,
    val accuracy: Int = 0,
    val activity: List<DayLoad> = emptyList(),
    val forecast: List<DayLoad> = emptyList(),
    val byLevel: Map<Int, Pair<Int, Int>> = emptyMap(),
    /** Les HSK blancs déjà passés, du plus récent au plus ancien. */
    val exams: List<ExamRecord> = emptyList()
)

class ProgressViewModel(
    private val progress: ProgressDao,
    private val catalog: CatalogDao,
    private val exams: ExamRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val horizon = HskDemand.horizon(settingsRepository.settings.first().goalLevel)
            val report = ProgressReport.of(
                states = progress.listStates().map { it.toDomain() },
                journal = progress.listEvents().map { it.toDomain() },
                demandsWriting = catalog.writeDemandedIds(horizon).toSet(),
                now = Instant.now()
            )
            _state.value = ProgressUiState(
                loading = false,
                mastered = report.mastered,
                learning = report.learning,
                struggling = report.struggling,
                streakDays = report.streakDays,
                minutesStudied = report.minutesStudied,
                accuracy = report.accuracy,
                activity = report.activity,
                forecast = report.forecast,
                byLevel = report.byLevel,
                exams = exams.examHistory()
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                ProgressViewModel(
                    container.progress, container.catalog, container.exams, container.settings
                )
            }
        }
    }
}
