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
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.toDomain
import fr.hanzicoach.domain.DayLoad
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.ProgressReport
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Un objet qui résiste, prêt à être montré.
 *
 * Le couple (objet, compétence) et non l'objet seul : on peut savoir tracer un caractère sans en
 * retrouver le ton, et dire « 候 est difficile » sans dire en quoi n'aide personne.
 */
data class Difficulty(
    val itemId: String,
    val label: String,
    val skill: Skill,
    val lapses: Int,
    /** La fiche de détail ne sait montrer qu'un caractère ; les mots et phrases ne s'ouvrent pas. */
    val openable: Boolean
)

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
    val resisting: List<Difficulty> = emptyList(),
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
                resisting = labelled(report.resisting),
                exams = exams.examHistory()
            )
        }
    }

    /**
     * Habille d'un glyphe les objets qui résistent, pour qu'ils s'écrivent à l'écran.
     *
     * Le choix et l'ordre sont faits par [ProgressReport] : ils suivent la même fragilité que
     * celle dont la révision libre tire le sien, et les laisser diverger annoncerait ici une carte
     * que la révision libre ne poserait pas en premier.
     *
     * Les états de progression ne portent aucun texte — les deux bases sont séparées —, donc le
     * catalogue est relu, mais seulement pour la dizaine de lignes montrées.
     */
    private suspend fun labelled(resisting: List<LearningState>): List<Difficulty> {
        if (resisting.isEmpty()) return emptyList()
        val labels = buildMap {
            resisting.filter { it.itemType == ItemType.CHARACTER }.map { it.itemId }
                .takeIf { it.isNotEmpty() }
                ?.let { catalog.labelsForCharacters(it).forEach { row -> put(row.id, row.label) } }
            resisting.filter { it.itemType == ItemType.WORD }.map { it.itemId }
                .takeIf { it.isNotEmpty() }
                ?.let { catalog.labelsForWords(it).forEach { row -> put(row.id, row.label) } }
        }
        return resisting.map {
            Difficulty(
                itemId = it.itemId,
                // Une phrase n'a pas de vignette qui tienne sur une ligne, et son identifiant ne
                // dirait rien : elle s'annonce par ce qu'elle est.
                label = labels[it.itemId] ?: "Phrase",
                skill = it.skill,
                lapses = it.lapses,
                openable = it.itemType == ItemType.CHARACTER && labels.containsKey(it.itemId)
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
