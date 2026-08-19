package fr.hanzicoach.ui.today

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.LevelStatus
import fr.hanzicoach.domain.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

data class TodayUiState(
    val loading: Boolean = true,
    val newCount: Int = 0,
    val reviewCount: Int = 0,
    val verificationCount: Int = 0,
    val estimatedMinutes: Int = 0,
    /** Niveau HSK en cours et son avancement : il n'est pas choisi, il se franchit. */
    val level: LevelStatus = LevelStatus(1, 0, 0)
) {
    val hasWork: Boolean get() = newCount + reviewCount + verificationCount > 0
}

class TodayViewModel(
    private val learning: LearningRepository,
    private val settingsRepository: SettingsRepository,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(TodayUiState())
    val state: StateFlow<TodayUiState> = _state.asStateFlow()

    init { refresh() }

    /** Recalculé à chaque retour sur l'onglet : une séance vient peut-être de s'achever. */
    fun refresh() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            // Le niveau courant sort du planificateur : c'est lui qui constate qu'un niveau est
            // terminé et ouvre le suivant, avant même de composer la séance.
            val input = learning.plannerInput(settings, Instant.now())
            val plan = planner.plan(input)
            _state.value = TodayUiState(
                loading = false,
                newCount = plan.countIn(Phase.DISCOVERY),
                reviewCount = plan.countIn(Phase.REVIEW),
                verificationCount = plan.countIn(Phase.VERIFICATION),
                estimatedMinutes = (plan.estimatedSeconds + 59) / 60,
                level = learning.levelStatus(input.targetLevel)
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                TodayViewModel(container.learning, container.settings)
            }
        }
    }
}

@Composable
fun TodayScreen(
    onStartSession: () -> Unit,
    viewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("你好 !", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("HSK ${state.level.level}", style = MaterialTheme.typography.headlineMedium)
        LinearProgressIndicator({ state.level.ratio }, Modifier.fillMaxWidth())
        Text(
            "${state.level.validated} / ${state.level.total} caractères validés" +
                if (state.level.level < LevelProgression.LAST_LEVEL) "  ·  ensuite HSK ${state.level.level + 1}" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        ElevatedCard(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Outlined.LocalFireDepartment, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Séance du jour", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (state.hasWork) buildString {
                        val parts = buildList {
                            if (state.newCount > 0) add("${state.newCount} nouveau${if (state.newCount > 1) "x" else ""}")
                            if (state.reviewCount > 0) add("${state.reviewCount} révision${if (state.reviewCount > 1) "s" else ""}")
                            if (state.verificationCount > 0) add("${state.verificationCount} à confirmer")
                        }
                        append(parts.joinToString(" · "))
                        append("  ·  ~${state.estimatedMinutes} min")
                    } else "Tout est à jour. Revenez demain.",
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Button(
                    onClick = onStartSession,
                    enabled = state.hasWork,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Commencer")
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric(state.newCount.toString(), "Nouveaux", Modifier.weight(1f))
            Metric(state.reviewCount.toString(), "À revoir", Modifier.weight(1f))
            Metric(state.verificationCount.toString(), "À confirmer", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Metric(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) {
    Column(Modifier.padding(14.dp)) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
