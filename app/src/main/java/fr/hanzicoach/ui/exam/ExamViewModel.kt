package fr.hanzicoach.ui.exam

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.ExamRepository
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.ExamOutcome
import fr.hanzicoach.domain.ExamPaper
import fr.hanzicoach.domain.GoalPlanner
import fr.hanzicoach.domain.LevelProgression
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

data class ExamUiState(
    val loading: Boolean = true,
    val level: Int = 1,
    val paper: ExamPaper? = null,
    val answers: List<Int?> = emptyList(),
    val index: Int = 0,
    val secondsLeft: Int = ExamPaper.DURATION_SECONDS,
    val outcome: ExamOutcome? = null,
    /** Vrai quand le temps a rendu la copie à la place de l'utilisateur. */
    val timedOut: Boolean = false,
    /** Le niveau que l'on proposera de viser ensuite, ou `null` au HSK 6. */
    val nextLevel: Int? = null,
    val nextLevelEpochDay: Long = 0,
    val decided: Boolean = false
) {
    val question get() = paper?.questions?.getOrNull(index)
    val total get() = paper?.questions?.size ?: 0
    val answered get() = answers.count { it != null }
    val finished get() = outcome != null
    val isLast get() = index >= total - 1
}

/**
 * Le déroulé d'un HSK blanc.
 *
 * Rien de ce qui se passe ici n'écrit d'état de révision. Un examen constate, il n'enseigne pas :
 * décaler les échéances de trente objets parce qu'on vient de les voir en épreuve fausserait le
 * calendrier des jours suivants, et compter ses réponses dans la réussite des quatorze derniers
 * jours ferait ralentir le rythme de quelqu'un qui vient d'échouer — c'est-à-dire au moment
 * précis où il a le plus besoin d'avancer. Seul le résultat est conservé, dans sa propre table.
 */
class ExamViewModel(
    private val exams: ExamRepository,
    private val progression: ProgressionRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ExamUiState())
    val state: StateFlow<ExamUiState> = _state.asStateFlow()

    private var ticker: Job? = null

    /** La composition de la copie : abandonnée pendant qu'elle se fait, elle lançait le chronomètre. */
    private var composing: Job? = null

    /**
     * Quel lancement a déjà été servi.
     *
     * Le ViewModel survit à la fermeture de l'écran — il est porté par l'Activity —, si bien que
     * repasser le blanc retombait sur la copie précédente, corrigée et tout : l'examen se
     * rouvrait directement sur son résultat. Le compteur de lancements est le même remède
     * qu'emploie déjà la séance du jour pour la même raison.
     */
    private var startedRun = -1

    fun start(level: Int, runId: Int) {
        if (startedRun == runId) return
        startedRun = runId
        ticker?.cancel()
        composing?.cancel()
        _state.value = ExamUiState()
        composing = viewModelScope.launch {
            val paper = exams.composeExam(level)
            _state.value = ExamUiState(
                loading = false,
                level = level,
                paper = paper,
                answers = List(paper.questions.size) { null }
            )
            if (!paper.isEmpty) countdown()
        }
    }

    /**
     * Le chronomètre, une seconde à la fois.
     *
     * À zéro, la copie est rendue en l'état plutôt que gelée : c'est ce que fait le vrai examen,
     * et laisser l'écran figé sur une question sans réponse n'apprendrait rien de plus.
     */
    private fun countdown() {
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (_state.value.secondsLeft > 0 && !_state.value.finished) {
                delay(1_000)
                val left = _state.value.secondsLeft - 1
                _state.value = _state.value.copy(secondsLeft = left.coerceAtLeast(0))
            }
            if (!_state.value.finished) submit(timedOut = true)
        }
    }

    /**
     * Abandonne la copie en cours : rien n'est enregistré, comme le promet l'écran.
     *
     * Le modèle survit à l'écran, et son chronomètre avec : sans ceci, la copie abandonnée était
     * rendue d'office à la fin du temps, et un score de quelques points s'inscrivait parmi les
     * HSK blancs vingt minutes plus tard.
     */
    fun abandon() {
        composing?.cancel()
        ticker?.cancel()
        if (!_state.value.finished) _state.value = ExamUiState()
    }

    fun answer(option: Int) {
        val current = _state.value
        if (current.finished) return
        _state.value = current.copy(
            answers = current.answers.toMutableList().also { it[current.index] = option }
        )
    }

    fun go(index: Int) {
        if (index in 0 until _state.value.total) _state.value = _state.value.copy(index = index)
    }

    fun next() = go(_state.value.index + 1)

    fun previous() = go(_state.value.index - 1)

    fun submit(timedOut: Boolean = false) {
        val current = _state.value
        val paper = current.paper ?: return
        if (current.finished) return
        ticker?.cancel()

        val outcome = paper.mark(current.answers)
        _state.value = current.copy(outcome = outcome, timedOut = timedOut)

        viewModelScope.launch {
            val now = Instant.now()
            exams.recordExam(outcome, now)
            if (!outcome.passed) return@launch

            // La date proposée pour le niveau suivant n'est pas un chiffre rond : c'est la
            // première qui soit tenable à la durée de séance actuelle. Suggérer « dans trois
            // mois » par habitude aurait reconduit, au niveau suivant, l'objectif intenable que
            // tout le reste de cette fonctionnalité s'emploie à éviter.
            val nextLevel = current.level + 1
            if (nextLevel > LevelProgression.LAST_LEVEL) return@launch
            val settings = settingsRepository.settings.first()
            val workload = progression.goalWorkload(nextLevel)
            _state.value = _state.value.copy(
                nextLevel = nextLevel,
                nextLevelEpochDay = GoalPlanner.earliestEpochDay(
                    workload,
                    settings.sessionMinutes * 60,
                    LocalDate.now().toEpochDay()
                )
            )
        }
    }

    /** Vise le niveau suivant : c'est ce qui rouvre la découverte, que le plafond avait fermée. */
    fun aimNext() {
        val current = _state.value
        val level = current.nextLevel ?: return
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            settingsRepository.update(
                settings.copy(goalLevel = level, goalEpochDay = current.nextLevelEpochDay)
            )
            _state.value = _state.value.copy(decided = true)
        }
    }

    /** Reste sur le niveau acquis : l'objectif ne bouge pas, les révisions continuent. */
    fun consolidate() {
        _state.value = _state.value.copy(decided = true)
    }

    override fun onCleared() {
        ticker?.cancel()
        super.onCleared()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                ExamViewModel(container.exams, container.progression, container.settings)
            }
        }
    }
}
