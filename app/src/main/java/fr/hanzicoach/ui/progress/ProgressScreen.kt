package fr.hanzicoach.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class DayLoad(val date: LocalDate, val count: Int)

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
    val byLevel: Map<Int, Pair<Int, Int>> = emptyMap()
)

class ProgressViewModel(private val progress: ProgressDao) : ViewModel() {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val today = now.atZone(zone).toLocalDate()

            val states = progress.listStates()
            val events = progress.listEvents()

            val writing = states.filter { it.skill == Skill.WRITING.name }
            val mastered = writing.count { it.stabilityDays >= LearningState.MASTERED_STABILITY_DAYS }
            val struggling = states.filter { it.lapses >= 2 }.map { it.itemId }.distinct().size

            // Série : on remonte les jours consécutifs d'activité depuis aujourd'hui.
            val activeDays = events.map { Instant.ofEpochMilli(it.reviewedAt).atZone(zone).toLocalDate() }.toSet()
            var streak = 0
            while (today.minusDays(streak.toLong()) in activeDays) streak++

            val activity = (13 downTo 0).map { offset ->
                val day = today.minusDays(offset.toLong())
                DayLoad(day, events.count { Instant.ofEpochMilli(it.reviewedAt).atZone(zone).toLocalDate() == day })
            }

            // Prévision de charge : combien de cartes arrivent à échéance chaque jour à venir.
            // C'est l'information qui manque le plus dans les applications de révision — elle
            // permet d'anticiper un pic plutôt que de le subir.
            val forecast = (0..29).map { offset ->
                val day = today.plusDays(offset.toLong())
                DayLoad(day, states.count {
                    Instant.ofEpochMilli(it.dueEpochMillis).atZone(zone).toLocalDate() == day
                })
            }

            // Ce tableau se lit comme l'avancement d'un niveau HSK, celui-là même que
            // `countValidatedForLevel` arbitre : il ne compte donc que des caractères. Y laisser
            // entrer les mots et les phrases afficherait un avancement que le passage de niveau
            // ne reconnaîtrait pas.
            val byLevel = states.filter { it.itemType == ItemType.CHARACTER.name }
                .groupBy { it.level }.mapValues { (_, rows) ->
                    val ids = rows.map { it.itemId }.distinct().size
                    val done = rows.filter {
                        it.skill == Skill.WRITING.name && it.stabilityDays >= LearningState.MASTERED_STABILITY_DAYS
                    }.map { it.itemId }.distinct().size
                    done to ids
                }

            _state.value = ProgressUiState(
                loading = false,
                mastered = mastered,
                learning = writing.size - mastered,
                struggling = struggling,
                streakDays = streak,
                minutesStudied = (events.sumOf { it.durationMillis } / 60_000).toInt(),
                accuracy = if (events.isEmpty()) 0 else events.count { it.success } * 100 / events.size,
                activity = activity,
                forecast = forecast,
                byLevel = byLevel
            )
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                ProgressViewModel(container.progress)
            }
        }
    }
}

@Composable
fun ProgressScreen(viewModel: ProgressViewModel = viewModel(factory = ProgressViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("Votre progression", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(state.mastered.toString(), "Maîtrisés", Modifier.weight(1f))
            Stat(state.learning.toString(), "En cours", Modifier.weight(1f))
            Stat("${state.streakDays} j", "Série", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("${state.accuracy} %", "Réussite", Modifier.weight(1f))
            Stat("${state.minutesStudied} min", "Étude", Modifier.weight(1f))
            Stat(state.struggling.toString(), "Difficiles", Modifier.weight(1f))
        }

        Section("Activité des 14 derniers jours") {
            BarChart(state.activity.map { it.count }, MaterialTheme.colorScheme.primary)
        }

        Section("Charge de révision à venir (30 jours)") {
            BarChart(state.forecast.map { it.count }, Color(0xFF81C784))
            Text(
                "Anticiper un pic permet d'alléger les nouveaux caractères avant qu'il n'arrive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.byLevel.isNotEmpty()) {
            Section("Maîtrise par niveau") {
                state.byLevel.toSortedMap().forEach { (level, pair) ->
                    val (done, total) = pair
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("HSK $level · $done / $total", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(
                            progress = { if (total == 0) 0f else done.toFloat() / total },
                            modifier = Modifier.fillMaxWidth(),
                            trackColor = Color(0xFFE4E1DE),
                            drawStopIndicator = {}
                        )
                    }
                }
            }
        }

        BackupSection(onImported = viewModel::refresh)
    }
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) {
    Column(Modifier.padding(12.dp)) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun BarChart(values: List<Int>, color: Color) {
    // Un graphique tout à zéro n'est qu'un grand blanc : mieux vaut le dire.
    if (values.all { it == 0 }) {
        Text(
            "Aucune donnée pour l'instant.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        return
    }
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        if (values.isEmpty()) return@Canvas
        val slot = size.width / values.size
        values.forEachIndexed { index, count ->
            val height = size.height * count / max
            drawRect(
                color = color,
                topLeft = Offset(index * slot + slot * .15f, size.height - height),
                size = Size(slot * .7f, height)
            )
        }
    }
}
