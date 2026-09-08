package fr.hanzicoach.ui.words

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.WordCell
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.ui.CellShape
import fr.hanzicoach.ui.characters.Mastery
import fr.hanzicoach.ui.characters.masteryColor
import fr.hanzicoach.ui.characters.toMastery
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class WordGridUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val cells: List<WordCell> = emptyList(),
    val mastery: Map<String, Mastery> = emptyMap()
) {
    fun masteryOf(wordId: String): Mastery = mastery[wordId] ?: Mastery.UNSEEN
    val masteredCount: Int get() = mastery.values.count { it == Mastery.MASTERED }
}

/**
 * La grille de maîtrise du vocabulaire, pendant de celle des caractères.
 *
 * Elle lit les mêmes états FSRS, filtrés sur la nature `WORD` : ce qu'un mot travaille — le
 * produire à partir de son sens, puis le prononcer — n'a pas les mêmes échéances que les
 * compétences d'un caractère. L'échelle de couleurs, elle, est partagée avec la grille des
 * caractères, faute de quoi le vert n'y voudrait pas dire la même chose d'un onglet à l'autre.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WordGridViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val level = MutableStateFlow(1)

    /** Suit l'objectif au lieu de le photographier — voir `CharacterGridViewModel.horizon`. */
    private val horizon = settingsRepository.settings
        .map { HskDemand.horizon(it.goalLevel) }
        .distinctUntilChanged()

    val state: StateFlow<WordGridUiState> = combine(level, horizon, ::Pair)
        .flatMapLatest { (selected, target) ->
            combine(
                catalog.wordCellsForLevel(selected, target),
                progress.masteryForLevel(selected, ItemType.WORD.name)
            ) { cells, rows ->
                // Ce que le programme attend de chaque mot : le tracé s'il demande tous ses
                // caractères à l'écrit, sa seule reconnaissance sinon. Juger les seconds sur une
                // production qu'ils n'auront jamais les laissait gris à jamais.
                val demand = cells.associate {
                    it.id to if (it.written) Skill.WORD_PRODUCTION else Skill.RECOGNITION
                }
                WordGridUiState(
                    loading = false,
                    level = selected,
                    cells = cells,
                    mastery = rows.toMastery(demand)
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WordGridUiState())

    init {
        viewModelScope.launch { level.value = settingsRepository.settings.first().targetLevel }
    }

    fun selectLevel(value: Int) { level.value = value }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                WordGridViewModel(container.catalog, container.progress, container.settings)
            }
        }
    }
}

@Composable
fun WordGridScreen(viewModel: WordGridViewModel = viewModel(factory = WordGridViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = state.level - 1) {
            (1..6).forEach { level ->
                Tab(
                    selected = state.level == level,
                    onClick = { viewModel.selectLevel(level) },
                    text = { Text("HSK $level") }
                )
            }
        }

        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(
                "${state.masteredCount} maîtrisés sur ${state.cells.size}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (state.cells.isEmpty()) 0f else state.masteredCount.toFloat() / state.cells.size },
                modifier = Modifier.fillMaxWidth(),
                color = masteryColor(Mastery.MASTERED),
                trackColor = Color(0xFFE4E1DE),
                drawStopIndicator = {}
            )
            Spacer(Modifier.height(6.dp))
            // Dit une fois, ici : sans cela un mot cherché et introuvable passerait pour un oubli
            // du catalogue, alors que c'est un choix — ces mots-là n'ont pas de carte à eux.
            Text(
                "Les mots d'un seul caractère se suivent dans la grille des caractères. Particules, " +
                    "classificateurs et démonstratifs, eux, s'apprennent dans les phrases à trou.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.loading) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }

        LazyVerticalGrid(
            // Plus large que la grille des caractères : une case porte ici le mot, sa
            // prononciation et son sens, et un mot de quatre caractères doit y tenir.
            columns = GridCells.Adaptive(minSize = 116.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(state.cells, key = { it.id }) { cell ->
                WordMasteryCell(cell, state.masteryOf(cell.id))
            }
        }
    }
}

/** Les deux fonds les plus sombres appellent un texte clair. */
private fun wordTextColor(mastery: Mastery): Color =
    if (mastery == Mastery.MASTERED || mastery == Mastery.STRUGGLING) Color.White else Color(0xFF1B1B1B)

@Composable
private fun WordMasteryCell(cell: WordCell, mastery: Mastery) {
    val text = wordTextColor(mastery)
    Column(
        Modifier
            .fillMaxWidth()
            .background(masteryColor(mastery), CellShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(cell.hanzi, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = text, maxLines = 1)
        Text(cell.pinyin, fontSize = 11.sp, color = text.copy(alpha = .8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            Meanings.first(cell.meanings),
            fontSize = 11.sp,
            color = text.copy(alpha = .8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
