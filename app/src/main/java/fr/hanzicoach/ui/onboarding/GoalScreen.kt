package fr.hanzicoach.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatWorkload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Ce que pèse le niveau visé, tel qu'il reste à faire aujourd'hui. */
data class GoalUiState(
    val level: Int = LevelProgression.FIRST_LEVEL,
    val epochDay: Long = 0,
    val remainingChars: Int = 0,
    val remainingWords: Int = 0,
    val measuring: Boolean = true,
    val saving: Boolean = false
)

class GoalViewModel(
    private val learning: LearningRepository,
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
        val workload = learning.goalWorkload(level)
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
            val settings = settingsRepository.settings.first()
            settingsRepository.update(
                settings.copy(
                    targetLevel = settings.targetLevel.coerceAtLeast(LevelProgression.FIRST_LEVEL),
                    goalLevel = current.level,
                    goalEpochDay = current.epochDay
                )
            )
            onSaved()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                GoalViewModel(container.learning, container.settings)
            }
        }
    }
}

/**
 * Première question de l'installation : quel HSK, et pour quand.
 *
 * On demande un niveau **et** une date, jamais l'un sans l'autre. Un niveau seul ne se traduit en
 * rien — « viser le HSK 4 » ne dit ni quel effort quotidien ni pour combien de temps —, et c'est
 * l'objection qui a longtemps fait qu'aucun objectif n'était demandé du tout. La date est ce qui
 * la lève : de ces deux nombres, l'application déduit tout le reste, à commencer par la durée de
 * séance qu'elle proposera à l'écran suivant.
 *
 * Aucune durée n'est demandée ici, et c'est délibéré : à ce stade l'application ne sait pas
 * encore ce que l'utilisateur connaît, et ne pourrait donc en proposer aucune qui vaille.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalScreen(
    onContinue: () -> Unit,
    viewModel: GoalViewModel = viewModel(factory = GoalViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now().toEpochDay() }
    val days = (state.epochDay - today).toInt()

    OnboardingScaffold(
        title = "Hanzi Coach",
        subtitle = "Apprendre les caractères chinois, un peu chaque jour."
    ) {
        Setting("Niveau visé", "HSK ${state.level}") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val levels = LevelProgression.FIRST_LEVEL..LevelProgression.LAST_LEVEL
                levels.forEachIndexed { index, level ->
                    SegmentedButton(
                        selected = level == state.level,
                        onClick = { viewModel.selectLevel(level) },
                        shape = SegmentedButtonDefaults.itemShape(index, levels.count())
                    ) { Text("$level") }
                }
            }
            Text(
                if (state.measuring) "…"
                else "Il vous reste " +
                    formatWorkload(state.remainingChars, state.remainingWords) +
                    " à savoir écrire pour ce niveau.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Setting("Date de l'examen", formatGoalDate(state.epochDay)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1L to "1 mois", 3L to "3 mois", 6L to "6 mois").forEach { (months, label) ->
                    val target = LocalDate.now().plusMonths(months).toEpochDay()
                    FilterChip(
                        selected = state.epochDay == target,
                        onClick = { viewModel.selectDate(target) },
                        label = { Text(label) }
                    )
                }
            }
            TextButton(onClick = { picking = true }) { Text("Choisir une date précise") }
            Text(
                "Dans $days jours. Cette date n'engage à rien : elle sert à calculer le travail " +
                    "quotidien qu'elle demande, et elle se repousse à tout moment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = { viewModel.save(onContinue) },
            enabled = !state.saving && days > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) { Text("Continuer") }

        Footnote(
            "Vous indiquerez ensuite ce que vous savez déjà — en cochant les caractères que vous " +
                "reconnaissez, ou en important une sauvegarde. La durée d'une séance sera calculée " +
                "à partir de là."
        )
    }

    if (picking) {
        // La borne basse est demain : une date passée ou aujourd'hui ne laisse aucun jour de
        // travail, et toute la suite du calcul divise par ce nombre de jours.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.epochDay * MILLIS_PER_DAY,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis / MILLIS_PER_DAY > today
            }
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { viewModel.selectDate(it / MILLIS_PER_DAY) }
                    picking = false
                }) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Annuler") } }
        ) { DatePicker(pickerState) }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L
