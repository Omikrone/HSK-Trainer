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
import fr.hanzicoach.domain.SessionSplit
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
    /**
     * En combien de fois la séance retenue se fera.
     *
     * Proposé ici plutôt que laissé aux réglages parce que c'est ici que la question se pose : la
     * date d'examen peut réclamer quarante-cinq minutes par jour, et découvrir après coup qu'on
     * s'est engagé à trois quarts d'heure d'affilée est le meilleur moyen de ne jamais commencer.
     */
    val blocks: Int = 1,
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

    /** La durée retenue mérite d'être coupée : la question du découpage se pose. */
    val splittable: Boolean get() = SessionSplit.splittable(chosen)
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
                blocks = SessionSplit.recommendedBlocks(recommended),
                reachable = today + required <= settings.goalEpochDay,
                earliestEpochDay = today + required
            )
        }
    }

    /**
     * Le découpage a été touché à la main : il cesse alors de suivre la durée.
     *
     * Tant qu'on n'y a pas touché, il vaut mieux qu'il suive — pousser le curseur de quinze à
     * quarante-cinq minutes doit proposer trois blocs, faute de quoi la recommandation n'aurait
     * de portée qu'à l'ouverture de l'écran.
     */
    private var blocksChosen = false

    fun choose(minutes: Int) {
        val current = _state.value
        _state.value = current.copy(
            chosen = minutes,
            blocks = if (blocksChosen) SessionSplit.blocks(minutes, current.blocks)
            else SessionSplit.recommendedBlocks(minutes)
        )
    }

    fun chooseBlocks(blocks: Int) {
        blocksChosen = true
        _state.value = _state.value.copy(blocks = blocks)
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
                settings.copy(
                    sessionMinutes = current.chosen,
                    dailyBlocks = current.blocks,
                    onboardingComplete = true
                )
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
@OptIn(ExperimentalMaterial3Api::class)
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

        // Le découpage ne s'affiche qu'au-dessus du seuil : couper un quart d'heure en deux ne
        // résout rien, et poser la question à qui ne l'a pas ferait un choix de plus à porter le
        // jour même où l'on demande déjà une date et une durée.
        if (state.splittable) {
            Setting(
                "En combien de fois",
                if (state.blocks == 1) "d'une traite" else "${state.blocks} fois"
            ) {
                val choices = 1..SessionSplit.maxBlocks(state.chosen)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    choices.forEachIndexed { index, blocks ->
                        SegmentedButton(
                            selected = blocks == state.blocks,
                            onClick = { viewModel.chooseBlocks(blocks) },
                            shape = SegmentedButtonDefaults.itemShape(index, choices.count())
                        ) {
                            Text(
                                if (blocks == 1) "D'une traite"
                                else "$blocks × ${state.chosen / blocks} min"
                            )
                        }
                    }
                }
                Text(
                    "${state.chosen} minutes d'affilée ne se trouvent pas tous les jours. La " +
                        "séance peut se faire en plusieurs fois dans la journée : c'est le même " +
                        "travail et la même durée, repris là où vous l'aviez laissé.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
