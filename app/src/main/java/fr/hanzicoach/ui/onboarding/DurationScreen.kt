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
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.domain.GoalWorkload
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatWorkload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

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
    private val learning: LearningRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(DurationUiState())
    val state: StateFlow<DurationUiState> = _state.asStateFlow()

    init { load() }

    private fun load() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val today = LocalDate.now().toEpochDay()
            val workload = learning.goalWorkload(settings.goalLevel)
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
            val settings = settingsRepository.settings.first()
            settingsRepository.update(settings.copy(goalEpochDay = target))
            load()
        }
    }

    /**
     * Dernier écrit de l'installation : la durée, et le drapeau qui la clôt.
     *
     * `onboardingComplete` ne veut plus dire « la durée est réglée » mais « l'installation est
     * finie » — c'est son dernier écran dans les deux cas, et c'est ce qui a évité d'ajouter un
     * quatrième drapeau pour une étape de plus.
     */
    fun save(onSaved: () -> Unit) {
        val current = _state.value
        if (current.saving) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            settingsRepository.update(
                settings.copy(sessionMinutes = current.chosen, onboardingComplete = true)
            )
            onSaved()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                DurationViewModel(container.learning, container.settings)
            }
        }
    }
}

/**
 * Seconde question de l'installation : combien de temps par jour.
 *
 * Elle vient après le triage, et pas avant, parce que c'est la seule position d'où l'on puisse y
 * répondre : la durée nécessaire dépend de ce qui reste à apprendre, et ce qui reste à apprendre
 * n'est connu qu'une fois le niveau du moment déclaré. Posée avant, la question ne pouvait
 * recevoir qu'un chiffre par défaut — quinze minutes pour tout le monde —, ce qui revenait à ne
 * pas la calculer.
 *
 * Le chiffre proposé n'est pas imposé : le curseur reste libre, et la carte dit d'où sort la
 * recommandation pour qu'on puisse en juger. Ce qui compte n'est pas qu'elle soit suivie mais
 * qu'elle soit motivée — un nombre sans justification se règle au hasard.
 */
@Composable
fun DurationScreen(
    onContinue: () -> Unit,
    viewModel: DurationViewModel = viewModel(factory = DurationViewModel.Factory)
) {
    val state by viewModel.state.collectAsState()

    if (state.loading) {
        Box(Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
        return
    }

    OnboardingScaffold(
        title = "Votre séance",
        subtitle = "HSK ${state.goalLevel} le ${formatGoalDate(state.goalEpochDay)} — " +
            "${state.daysLeft} jours."
    ) {
        Setting("Durée d'une séance", "${state.chosen} min") {
            Slider(
                state.chosen.toFloat(),
                { viewModel.choose(it.toInt()) },
                valueRange = GoalPlanner.MIN_MINUTES.toFloat()..GoalPlanner.MAX_MINUTES.toFloat(),
                steps = 7
            )
            Text(
                "Il vous reste " +
                    formatWorkload(state.workload?.remainingChars ?: 0, state.workload?.remainingWords ?: 0) +
                    ". À ${state.chosen} minutes par jour, cela fait environ " +
                    "${state.charsPerDay} caractère${if (state.charsPerDay > 1) "s" else ""} et " +
                    "${state.wordsPerDay} mot${if (state.wordsPerDay > 1) "s" else ""} neufs par jour, " +
                    "révisions comprises.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.chosen != state.recommended) {
                Text(
                    "Recommandé pour tenir la date : ${state.recommended} min.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // On ne laisse pas partir sur une date qu'aucune durée de séance ne peut tenir : le
        // constat serait le même le lendemain, mais après une première séance passée à croire
        // que le compte y était.
        if (!state.reachable) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cette date est hors d'atteinte", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Même à ${GoalPlanner.MAX_MINUTES} minutes par jour, il faudrait aller " +
                            "jusqu'au ${formatGoalDate(state.earliestEpochDay)}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = viewModel::postpone,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Repousser au ${formatGoalDate(state.earliestEpochDay)}") }
                }
            }
        }

        Button(
            onClick = { viewModel.save(onContinue) },
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) { Text("Commencer") }

        Footnote(
            "Le nombre de nouveaux caractères, mots et phrases par jour ne se règle pas : il " +
                "s'ajuste tout seul sur votre retard et vos oublis. La durée, elle, se change à " +
                "tout moment dans les paramètres."
        )
    }
}
