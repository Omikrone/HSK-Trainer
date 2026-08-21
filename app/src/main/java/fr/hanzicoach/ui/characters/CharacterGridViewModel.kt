package fr.hanzicoach.ui.characters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterCell
import fr.hanzicoach.data.progress.ItemType
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant

data class GridUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val cells: List<CharacterCell> = emptyList(),
    val mastery: Map<String, Mastery> = emptyMap()
) {
    fun masteryOf(charId: String): Mastery = mastery[charId] ?: Mastery.UNSEEN
    val masteredCount: Int get() = mastery.values.count { it == Mastery.MASTERED }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CharacterGridViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val level = MutableStateFlow(1)

    /**
     * Une seule requête par niveau (~250 à 440 lignes de texte léger), recroisée avec les états
     * de progression. La V1 chargeait les 1 940 caractères et les 5 399 mots dans un état global
     * reconstruit à chaque réponse.
     */
    val state: StateFlow<GridUiState> = level
        .flatMapLatest { selected ->
            combine(
                catalog.cellsForLevel(selected),
                progress.masteryForLevel(selected, ItemType.CHARACTER.name)
            ) { cells, rows ->
                GridUiState(
                    loading = false,
                    level = selected,
                    cells = cells,
                    mastery = rows.toMastery()
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridUiState())

    init {
        viewModelScope.launch {
            level.value = settingsRepository.settings.first().targetLevel
        }
    }

    fun selectLevel(value: Int) { level.value = value }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                CharacterGridViewModel(container.catalog, container.progress, container.settings)
            }
        }
    }
}

/**
 * Réduit les états par compétence à une seule couleur par caractère.
 *
 * L'écriture pèse plus lourd que la reconnaissance ou la prononciation dans le verdict : savoir
 * tracer un caractère implique presque toujours de le reconnaître, l'inverse est faux. Une case
 * verte doit donc vouloir dire « je sais l'écrire », pas « je crois l'avoir déjà vu ».
 */
internal fun List<MasteryRow>.toMastery(now: Instant = Instant.now()): Map<String, Mastery> =
    groupBy { it.itemId }.mapValues { (_, rows) ->
        when {
            rows.any { it.lapses >= 2 } -> Mastery.STRUGGLING
            else -> {
                // La compétence de production tranche : l'écriture pour un caractère, le tracé
                // du mot pour un mot. À défaut, c'est la plus fragile qui parle.
                val production = rows.firstOrNull { it.skill == Skill.WRITING.name }
                    ?: rows.firstOrNull { it.skill == Skill.WORD_PRODUCTION.name }
                val reference = production ?: rows.minByOrNull { it.stabilityDays }
                val stability = reference?.stabilityDays ?: 0.0
                when {
                    reference == null -> Mastery.UNSEEN
                    stability >= LearningState.MASTERED_STABILITY_DAYS -> Mastery.MASTERED
                    stability >= SOLID_STABILITY_DAYS -> Mastery.SOLID
                    else -> Mastery.LEARNING
                }
            }
        }
    }

/** Une semaine de stabilité : le caractère tient, sans être encore acquis. */
private const val SOLID_STABILITY_DAYS = 7.0
