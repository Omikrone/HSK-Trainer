package fr.hanzicoach.ui.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ExamRecord
import fr.hanzicoach.data.ExamRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.MasteryRow
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.domain.AnswerTime
import fr.hanzicoach.domain.DayLoad
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.ProgressReport
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.StudyDay
import fr.hanzicoach.domain.StudyMark
import fr.hanzicoach.ui.ItemStage
import fr.hanzicoach.ui.characters.nextReview
import fr.hanzicoach.ui.stageOf
import fr.hanzicoach.ui.struggles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * Un niveau HSK de « Par niveau » : ce qui est solide, ce qui est entamé (en cours ou fragile) et
 * ce que le niveau compte en tout, caractères et mots ensemble.
 */
data class LevelBar(val level: Int, val solid: Int, val started: Int, val total: Int) {
    val solidRatio: Float get() = if (total == 0) 0f else solid.toFloat() / total
    val startedRatio: Float get() = if (total == 0) 0f else started.toFloat() / total
    val percent: Int get() = if (total == 0) 0 else solid * 100 / total
}

/** Une ligne de « Difficiles » : de quoi la lire, et rouvrir sa fiche. */
data class DifficultRow(
    val itemId: String,
    val hanzi: String,
    /** Pinyin numéroté (`gei3`), coloré par ton à l'affichage. */
    val pinyin: String,
    /** Premier sens français, affiché entre parenthèses. */
    val meaning: String,
    /** « raté 3× · ↻ demain ». */
    val detail: String
)

data class ProgressUiState(
    val loading: Boolean = true,
    val solid: Int = 0,
    val learning: Int = 0,
    val fragile: Int = 0,
    val levels: List<LevelBar> = emptyList(),
    /** Les 4 semaines, du lundi de la première au dimanche de la semaine en cours. */
    val weeks: List<StudyMark> = emptyList(),
    /** Les 7 prochains jours, aujourd'hui en tête. */
    val forecast: List<DayLoad> = emptyList(),
    val difficult: List<DifficultRow> = emptyList(),
    /** Les derniers examens blancs, le plus récent en tête. */
    val exams: List<ExamRecord> = emptyList()
)

/** Un caractère ou un mot du programme, avec ce qu'on en sait. */
private class Tracked(
    val id: String,
    val hanzi: String,
    val pinyin: String,
    val meanings: String,
    val level: Int,
    val demand: Skill,
    val rows: List<MasteryRow>
) {
    val stage: ItemStage = stageOf(rows, demand)
    val lapses: Int get() = rows.maxOfOrNull { it.lapses } ?: 0
}

/**
 * L'onglet Progrès : où l'on en est par niveau, les jours travaillés, ce qui arrive, ce qui
 * résiste. Pas de série, pas de minutes ni de pourcentage de réussite.
 *
 * Les stades sont ceux du lexique (voir [stageOf]), sur les mêmes caractères et mots : un mot
 * compté solide ici porte le point plein là-bas.
 */
class ProgressViewModel(
    private val catalog: CatalogDao,
    private val progress: ProgressDao,
    private val exams: ExamRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state

    private var refreshJob: Job? = null

    /** Relu à chaque retour sur l'onglet : une séance, un import ou un réglage a pu tout changer. */
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val horizon = HskDemand.horizon(settings.goalLevel)
            val characters = catalog.lexiconCharacters()
            val words = catalog.lexiconWords(horizon)
            val characterRows = progress.masteryAll(ItemType.CHARACTER.name).groupBy { it.itemId }
            val wordRows = progress.masteryAll(ItemType.WORD.name).groupBy { it.itemId }
            // Le même filtre qu'Aujourd'hui : sans les phrases, leurs cartes ne viennent pas.
            val dueTimes = progress.listStates()
                .filter { settings.sentencesEnabled || it.itemType != ItemType.SENTENCE.name }
                .map { Instant.ofEpochMilli(it.dueEpochMillis) }
            val since = StudyDay.start(ProgressReport.gridStart(now, zone), zone).toEpochMilli()
            val answers = progress.answersSince(since)
                .map { AnswerTime(Instant.ofEpochMilli(it.reviewedAt), it.durationMillis) }
            val examRecords = exams.examHistory().take(MAX_EXAMS)

            _state.value = withContext(Dispatchers.Default) {
                val tracked = characters.map { row ->
                    Tracked(
                        row.id, row.glyph, row.pinyin, row.meanings, row.level,
                        HskDemand.of(row.writeLevel, horizon), characterRows[row.id].orEmpty()
                    )
                } + words.map { row ->
                    Tracked(
                        row.id, row.hanzi, row.pinyin, row.meanings, row.level,
                        if (row.written) Skill.WORD_PRODUCTION else Skill.RECOGNITION,
                        wordRows[row.id].orEmpty()
                    )
                }
                ProgressUiState(
                    loading = false,
                    solid = tracked.count { it.stage == ItemStage.SOLID },
                    learning = tracked.count { it.stage == ItemStage.LEARNING },
                    fragile = tracked.count { it.stage == ItemStage.FRAGILE },
                    levels = levelBars(
                        tracked.map { it.level to it.stage },
                        settings.targetLevel,
                        settings.goalLevel
                    ),
                    weeks = ProgressReport.weeks(answers, settings.sessionMinutes, now, zone),
                    forecast = ProgressReport.forecast(dueTimes, now, zone),
                    difficult = tracked.filter { it.rows.struggles() }
                        .sortedWith(
                            compareByDescending<Tracked> { it.lapses }
                                .thenBy { item -> item.rows.minOf { it.dueEpochMillis } }
                        )
                        .take(MAX_DIFFICULT)
                        .map { item ->
                            DifficultRow(
                                itemId = item.id,
                                hanzi = item.hanzi,
                                pinyin = item.pinyin,
                                meaning = Meanings.first(item.meanings),
                                detail = listOfNotNull(
                                    "raté ${item.lapses}×",
                                    nextReview(item.rows, item.demand, now, zone)
                                ).joinToString(" · ")
                            )
                        },
                    exams = examRecords
                )
            }
        }
    }

    companion object {
        const val MAX_DIFFICULT = 5
        const val MAX_EXAMS = 3

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                ProgressViewModel(container.catalog, container.progress, container.exams, container.settings)
            }
        }
    }
}

/**
 * Les barres « Par niveau », du HSK 1 au plus haut niveau utile : le niveau suivi, l'objectif, ou
 * le plus haut où quelque chose est entamé.
 *
 * @param items le niveau et le stade de chaque caractère et de chaque mot du programme.
 */
internal fun levelBars(items: List<Pair<Int, ItemStage>>, targetLevel: Int, goalLevel: Int): List<LevelBar> {
    val reached = items.filter { it.second != ItemStage.NEW }.maxOfOrNull { it.first } ?: 1
    val shown = maxOf(targetLevel, goalLevel, reached).coerceIn(1, LevelProgression.LAST_LEVEL)
    val byLevel = items.groupBy({ it.first }, { it.second })
    return (1..shown).map { level ->
        val stages = byLevel[level].orEmpty()
        LevelBar(
            level = level,
            solid = stages.count { it == ItemStage.SOLID },
            started = stages.count { it == ItemStage.LEARNING || it == ItemStage.FRAGILE },
            total = stages.size
        )
    }
}
