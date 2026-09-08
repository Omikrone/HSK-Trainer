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
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class GridUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val cells: List<CharacterCell> = emptyList(),
    val mastery: Map<String, Mastery> = emptyMap(),
    /** Jusqu'où le standard sera suivi, pour dire de chaque case ce qu'il en exige. */
    val horizon: Int = LevelProgression.LAST_LEVEL
) {
    fun masteryOf(charId: String): Mastery = mastery[charId] ?: Mastery.UNSEEN
    val masteredCount: Int get() = mastery.values.count { it == Mastery.MASTERED }

    /** Le standard demande de savoir tracer ce caractère, et pas seulement de le reconnaître. */
    fun demandsWriting(cell: CharacterCell): Boolean =
        HskDemand.of(cell.writeLevel, horizon) == Skill.WRITING

    val toWriteCount: Int get() = cells.count(::demandsWriting)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CharacterGridViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val level = MutableStateFlow(1)

    /**
     * L'horizon **suit** l'objectif, il ne le photographie pas.
     *
     * Il était lu une seule fois à la création du modèle de vue. Changer d'objectif en cours de
     * route laissait donc la grille peindre selon l'ancien programme jusqu'au prochain démarrage
     * du processus — et les cases changeaient de couleur « toutes seules », le lendemain, sans
     * qu'aucune carte n'ait été jouée entre-temps. C'est exactement ce qu'on croit voir quand on
     * croit avoir oublié un caractère : la grille rattrapait en silence un changement de la veille.
     */
    private val horizon = settingsRepository.settings
        .map { HskDemand.horizon(it.goalLevel) }
        .distinctUntilChanged()

    /**
     * Une seule requête par niveau (~250 à 440 lignes de texte léger), recroisée avec les états
     * de progression. La V1 chargeait les 1 940 caractères et les 5 399 mots dans un état global
     * reconstruit à chaque réponse.
     */
    val state: StateFlow<GridUiState> = level
        .flatMapLatest { selected ->
            combine(
                catalog.cellsForLevel(selected),
                progress.masteryForLevel(selected, ItemType.CHARACTER.name),
                horizon
            ) { cells, rows, target ->
                val demand = cells.associate { it.id to HskDemand.of(it.writeLevel, target) }
                GridUiState(
                    loading = false,
                    level = selected,
                    cells = cells,
                    mastery = rows.toMastery(demand),
                    horizon = target
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridUiState())

    init {
        // Le niveau, lui, reste une photographie : c'est un onglet, que l'utilisateur déplace
        // ensuite à la main. Le rebrancher sur les réglages ramènerait la grille à son niveau
        // visé sous les doigts de qui consulte un autre niveau.
        viewModelScope.launch { level.value = settingsRepository.settings.first().targetLevel }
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
 * Réduit les états par compétence à une seule couleur par objet.
 *
 * **La compétence qui tranche est celle que le standard exige**, et non l'écriture partout. Tant
 * que l'application faisait tracer les 246 caractères du HSK 1, faire trancher l'écriture était
 * juste : une case verte devait vouloir dire « je sais l'écrire », pas « je crois l'avoir déjà
 * vu ». Depuis qu'elle suit la liste officielle, 151 de ces caractères ne recevront jamais d'état
 * d'écriture — les faire juger par elle les laissait orange à vie, quand ils sont acquis au sens
 * où le HSK l'entend.
 *
 * L'écriture reste acceptée là où seule la lecture est demandée : elle la contient (voir
 * [HskDemand.satisfiedBy]). C'est ce qui rend leur couleur aux caractères tracés sous l'ancien
 * modèle.
 *
 * Le rouge, lui, se décide sur la dernière réponse et non sur le compte d'oublis, qui ne redescend
 * jamais. Le corriger par un seuil de stabilité ne suffisait pas : il fallait encore une semaine de
 * stabilité pour quitter le rouge, soit trois ou quatre révisions justes sur une dizaine de jours,
 * pendant lesquelles réussir la carte ne changeait rien de visible. La case dit maintenant « je
 * viens de le rater », et s'éclaircit à la première reprise réussie — voir [LearningState.struggling].
 *
 * @param demand ce que le programme attend de chaque objet ; à défaut, l'écriture, qui est
 *   l'exigence la plus forte.
 */
internal fun List<MasteryRow>.toMastery(demand: Map<String, Skill> = emptyMap()): Map<String, Mastery> =
    groupBy { it.itemId }.mapValues { (itemId, rows) ->
        val accepted = HskDemand.satisfiedBy(demand[itemId] ?: Skill.WRITING).map { it.name }
        // La compétence exigée tranche ; à défaut d'en avoir un état, c'est la plus fragile de
        // celles qui existent qui parle.
        val reference = rows.filter { it.skill in accepted }.maxByOrNull { it.stabilityDays }
            ?: rows.minByOrNull { it.stabilityDays }
        val stability = reference?.stabilityDays ?: 0.0
        when {
            reference == null -> Mastery.UNSEEN
            // « En difficulté » se juge sur la dernière réponse et non sur le passé : un oubli
            // ancien ne condamne plus la case au rouge une fois le caractère repris (voir
            // [LearningState.struggling]).
            rows.any { it.struggles } -> Mastery.STRUGGLING
            stability >= LearningState.MASTERED_STABILITY_DAYS -> Mastery.MASTERED
            stability >= LearningState.SOLID_STABILITY_DAYS -> Mastery.SOLID
            else -> Mastery.LEARNING
        }
    }

/**
 * Cette ligne est encore en difficulté : la même règle que [LearningState.struggling], sur la vue
 * allégée que lit la grille.
 */
private val MasteryRow.struggles: Boolean
    get() = lapses >= LearningState.LAPSES_BEFORE_STRUGGLING && lastMissed
