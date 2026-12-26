package fr.hanzicoach.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.SessionBlock
import fr.hanzicoach.domain.StudyDay
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Une ligne « À reprendre » : un caractère ou un mot raté plusieurs fois, raté encore la dernière fois. */
data class RetakeRow(
    val itemId: String,
    val isWord: Boolean,
    val hanzi: String,
    /** Pinyin numéroté (`gei3`), coloré par ton à l'affichage. */
    val pinyin: String,
    /** Premier sens français, affiché entre parenthèses. */
    val meaning: String,
    val lapses: Int
)

/**
 * L'accueil refait (docs/REFONTE.md, « Aujourd'hui ») : une carte, un bouton.
 *
 * Plus de rythme expliqué, d'objectif recalculé ni de compteurs : la séance du jour, ce qu'elle
 * contient en trois chiffres, les jours de la semaine où l'on a pratiqué, et les quelques cartes
 * qui résistent.
 */
data class TodayUiState(
    val loading: Boolean = true,
    /** Niveau visé, pour « Objectif HSK 2 » sous le titre. */
    val goalLevel: Int = 0,
    /** Nouveautés de la séance, « Retrouver » compris : une découverte pas encore retrouvée reste à faire. */
    val newCount: Int = 0,
    /** Révisions et vérifications : ce qui est dû. */
    val reviewCount: Int = 0,
    /**
     * Ce qui a été raté et revient : rattrapages de la séance interrompue et ré-enseignements. Le
     * même mot que la pastille « Reprise » des cartes concernées.
     */
    val retakeCount: Int = 0,
    val estimatedMinutes: Int = 0,
    val answeredToday: Int = 0,
    /** Le bloc qui s'ouvrira, quand la journée est découpée en plusieurs fois. */
    val block: SessionBlock? = null,
    /** Cartes dues d'ici la fin de demain, d'après les échéances déjà posées : rien n'est recalculé. */
    val tomorrowCount: Int = 0,
    /** Du lundi au dimanche de la semaine en cours : vrai si l'on a répondu à au moins une carte ce jour-là. */
    val week: List<Boolean> = List(7) { false },
    /** Rang d'aujourd'hui dans [week] (0 = lundi). */
    val todayIndex: Int = 0,
    val retakes: List<RetakeRow> = emptyList()
) {
    val hasWork: Boolean get() = newCount + reviewCount + retakeCount > 0

    /** La séance du jour est faite : on montre « Séance faite » et « Encore 5 min ». */
    val doneForToday: Boolean get() = !hasWork && answeredToday > 0

    val splitDay: Boolean get() = hasWork && block?.split == true

    val practisedDays: Int get() = week.count { it }
}

class TodayViewModel(
    private val learning: LearningRepository,
    private val recorder: ReviewRecorder,
    private val settingsRepository: SettingsRepository,
    private val progress: ProgressDao,
    private val catalog: CatalogDao,
    private val planner: DailySessionPlanner = DailySessionPlanner(),
    private val zone: ZoneId = ZoneId.systemDefault()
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
            val day = learning.openDay(settings, Instant.now())
            val input = day.input
            // La même composition que celle que la séance servira, et non une seconde faite ici :
            // le bloc annoncé sur le bouton est alors forcément celui qui s'ouvrira (voir
            // [DailySessionPlanner.composeDay]).
            val composed = planner.composeDay(input, settings.sessionBlocks)
            val plan = composed.plan
            val today = StudyDay.of(input.now, zone)
            val states = progress.listStates()
                .filter { settings.sentencesEnabled || it.itemType != ItemType.SENTENCE.name }
            val monday = today.with(DayOfWeek.MONDAY)
            val practised = progress.answerTimesSince(StudyDay.start(monday, zone).toEpochMilli())
                .mapTo(HashSet()) { StudyDay.of(Instant.ofEpochMilli(it), zone) }
            val tomorrow = today.plusDays(1)
            _state.value = TodayUiState(
                loading = false,
                goalLevel = settings.goalLevel,
                newCount = plan.newItemCount,
                reviewCount = plan.countIn(Phase.REVIEW) + plan.countIn(Phase.VERIFICATION),
                // Ignorés, une journée où il ne restait qu'eux se disait terminée, sans bouton
                // pour les faire.
                retakeCount = plan.countIn(Phase.RECOVERY) + plan.countIn(Phase.RELEARNING),
                estimatedMinutes = (plan.estimatedSeconds + 59) / 60,
                answeredToday = recorder.answeredToday(input.now),
                block = composed.block,
                tomorrowCount = states.count {
                    !StudyDay.of(Instant.ofEpochMilli(it.dueEpochMillis), zone).isAfter(tomorrow)
                },
                week = (0L until 7L).map { monday.plusDays(it) in practised },
                todayIndex = today.dayOfWeek.value - 1,
                retakes = retakes(states)
            )
        }
    }

    /**
     * Les cartes qui résistent : ratées au moins [LearningState.LAPSES_BEFORE_STRUGGLING] fois, et
     * encore à la dernière réponse — la même règle que les « difficiles » de Progrès. Les plus
     * ratées d'abord, une ligne par caractère ou mot, trois au plus.
     */
    private suspend fun retakes(states: List<LearningStateEntity>): List<RetakeRow> {
        val candidates = states
            .filter { it.lapses >= LearningState.LAPSES_BEFORE_STRUGGLING && it.itemType != ItemType.SENTENCE.name }
            .sortedByDescending { it.lapses }
            // La requête des derniers ratés est faite pour une courte liste (voir [ProgressDao.lastMissedIn]).
            .take(MAX_CANDIDATES)
        if (candidates.isEmpty()) return emptyList()
        val missed = progress.lastMissedIn(candidates.map { it.itemId }.distinct())
            .mapTo(HashSet()) { it.itemId to it.skill }
        return candidates
            .filter { (it.itemId to it.skill) in missed }
            .distinctBy { it.itemId }
            .take(MAX_RETAKES)
            .mapNotNull { state -> rowFor(state) }
    }

    private suspend fun rowFor(state: LearningStateEntity): RetakeRow? =
        if (state.itemType == ItemType.WORD.name) {
            catalog.wordDetail(state.itemId)?.let {
                RetakeRow(it.id, true, it.hanzi, it.pinyin, Meanings.first(it.meanings), state.lapses)
            }
        } else {
            catalog.detail(state.itemId)?.let {
                RetakeRow(it.id, false, it.glyph, it.pinyin, Meanings.first(it.meanings), state.lapses)
            }
        }

    companion object {
        const val MAX_RETAKES = 3
        private const val MAX_CANDIDATES = 60

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                TodayViewModel(
                    container.learning, container.recorder, container.settings,
                    container.progress, container.catalog
                )
            }
        }
    }
}
