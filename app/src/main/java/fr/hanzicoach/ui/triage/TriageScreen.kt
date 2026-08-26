package fr.hanzicoach.ui.triage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterCell
import fr.hanzicoach.domain.CharacterRef
import fr.hanzicoach.domain.Claim
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.Declaration
import fr.hanzicoach.ui.GlyphCell
import fr.hanzicoach.ui.progress.ImportControl
import fr.hanzicoach.ui.glyphStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/** Les trois états que fait défiler un appui sur une case. */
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
    private val learning: LearningRepository,
    private val settingsRepository: SettingsRepository,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(TriageUiState())
    val state: StateFlow<TriageUiState> = _state.asStateFlow()

    init { selectLevel(1) }

    fun selectLevel(level: Int) {
        viewModelScope.launch {
            val cells = catalog.cellsForLevelOnce(level)
            val refs = catalog.refsByIntroOrder(level, limit = 2000, offset = 0)
                .filter { it.level == level }
                .associate { it.id to it.strokeCount }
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
                    CharacterRef(charId, cell.level, cell.introOrder, current.strokeCounts[charId] ?: 8),
                    if (mark == TriageMark.WRITTEN) Claim.WRITTEN else Claim.RECOGNISED
                )
            }
            val settings = settingsRepository.settings.first()
            // L'étalement des déclarations se règle sur la séance que l'utilisateur a demandée,
            // et non sur une constante : c'est elle qui décide du nombre de vérifications qu'une
            // journée peut absorber, donc du rythme auquel il est honnête de les échelonner.
            learning.applyTriage(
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
                TriageViewModel(container.catalog, container.learning, container.settings)
            }
        }
    }
}

/** Couleurs fixes, hors composition : une case de grille ne doit rien coûter de plus. */
private fun markColor(mark: TriageMark): Color = when (mark) {
    TriageMark.UNKNOWN -> Color(0xFFE4E1DE)
    TriageMark.RECOGNISED -> Color(0xFF81C784)
    TriageMark.WRITTEN -> Color(0xFF2E7D32)
}

@Composable
fun TriageScreen(
    onDone: () -> Unit,
    viewModel: TriageViewModel = viewModel(factory = TriageViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${state.recognisedCount} déclaré(s) connu(s), dont ${state.writtenCount} à l'écrit",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = { viewModel.finish(onDone) },
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(if (state.saving) "Enregistrement…" else "Terminer")
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Ce que vous connaissez déjà", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Marquez les caractères que vous pensez connaître. Ils ne seront pas mis de côté : " +
                        "ils reviendront rapidement en révision pour être confirmés, étalés sur plusieurs semaines.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // La seconde façon de déclarer son niveau, et la plus exacte quand elle est
                // possible : une sauvegarde sait ce que le triage ne fait que supposer. Elle
                // n'était offerte que tout au fond de l'onglet Progrès, là où quelqu'un qui
                // vient d'installer l'application ne va pas — de sorte qu'une réinstallation
                // commençait par cocher à la main ce que le fichier disait déjà.
                ImportControl(
                    onImported = onDone,
                    keepGoal = true,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            PrimaryScrollableTabRow(selectedTabIndex = state.level - 1) {
                (1..6).forEach { level ->
                    Tab(state.level == level, onClick = { viewModel.selectLevel(level) }, text = { Text("HSK $level") })
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton({ viewModel.markAll(TriageMark.RECOGNISED) }, Modifier.weight(1f)) {
                    Text("Tout reconnaître", textAlign = TextAlign.Center)
                }
                OutlinedButton({ viewModel.markAll(TriageMark.UNKNOWN) }, Modifier.weight(1f)) {
                    Text("Tout décocher", textAlign = TextAlign.Center)
                }
            }

            Legend()

            if (state.loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 56.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.cells, key = { it.id }) { cell ->
                    val mark = state.marks[cell.id] ?: TriageMark.UNKNOWN
                    GlyphCell(
                        glyph = cell.glyph,
                        background = markColor(mark),
                        style = glyphStyle(onDarkBackground = mark == TriageMark.WRITTEN)
                    ) {
                        viewModel.cycle(cell.id)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() = FlowRow(
    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    listOf(
        TriageMark.UNKNOWN to "Inconnu",
        TriageMark.RECOGNISED to "Je le reconnais",
        TriageMark.WRITTEN to "Je sais l'écrire"
    ).forEach { (mark, label) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(markColor(mark)))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
