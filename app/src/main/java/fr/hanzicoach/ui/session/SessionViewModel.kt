package fr.hanzicoach.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.catalog.CharacterDetail
import fr.hanzicoach.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/** Tout ce qu'il faut pour afficher une carte, chargé à la demande. */
data class LoadedCard(
    val card: Card,
    val detail: CharacterDetail,
    val strokesJson: String,
    val mediansJson: String,
    /** Mots courants contenant ce caractère, pour donner du contexte. */
    val examples: List<String> = emptyList()
)

/**
 * Ce qu'on est venu faire. La séance du jour construit l'acquisition et l'enregistre ; la
 * révision libre ne fait que rejouer, sans écrire un seul état FSRS.
 */
enum class SessionMode {
    /** La séance composée par le planificateur : découverte, vérification, révision. */
    DAILY,

    /** Reprise libre des caractères déjà connus, les plus fragiles d'abord. */
    PRACTICE;

    val isPractice: Boolean get() = this == PRACTICE
}

data class SessionUiState(
    val mode: SessionMode = SessionMode.DAILY,
    val loading: Boolean = true,
    val plan: SessionPlan = SessionPlan(emptyList()),
    val index: Int = 0,
    val loaded: LoadedCard? = null,
    val finished: Boolean = false,
    val answered: Int = 0,
    val correct: Int = 0,
    val secondsSpent: Int = 0
) {
    val remaining: Int get() = (plan.cards.size - index).coerceAtLeast(0)
    val progress: Float get() = if (plan.cards.isEmpty()) 0f else index.toFloat() / plan.cards.size
}

class SessionViewModel(
    private val catalog: CatalogDao,
    private val learning: LearningRepository,
    private val settingsRepository: SettingsRepository,
    private val mode: SessionMode = SessionMode.DAILY,
    private val planner: DailySessionPlanner = DailySessionPlanner()
) : ViewModel() {

    private val _state = MutableStateFlow(SessionUiState(mode = mode))
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private var cardStartedAt: Long = System.currentTimeMillis()

    init {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val input = learning.plannerInput(settings, Instant.now())
            val plan = if (mode.isPractice) planner.freeReview(input) else planner.plan(input)
            _state.value = SessionUiState(mode = mode, loading = false, plan = plan, finished = plan.cards.isEmpty())
            loadCurrent()
        }
    }

    private suspend fun loadCurrent() {
        val current = _state.value
        val card = current.plan.cards.getOrNull(current.index)
        if (card == null) {
            _state.value = current.copy(loaded = null, finished = true)
            return
        }
        val detail = catalog.detail(card.charId)
        val graphics = catalog.graphics(card.charId)
        if (detail == null || graphics == null) {
            // Catalogue incohérent : on saute la carte plutôt que de bloquer la séance.
            _state.value = current.copy(index = current.index + 1)
            loadCurrent()
            return
        }
        val examples = catalog.wordsContaining(card.charId, limit = 3).map { "${it.hanzi} — ${it.meanings.substringBefore(';')}" }
        cardStartedAt = System.currentTimeMillis()
        _state.value = current.copy(
            loaded = LoadedCard(card, detail, graphics.strokesJson, graphics.mediansJson, examples)
        )
    }

    /** Note la carte courante et passe à la suivante. */
    fun answer(rating: Rating, failedChecks: Int, hintsUsed: Int) {
        val current = _state.value
        val loaded = current.loaded ?: return
        val elapsed = System.currentTimeMillis() - cardStartedAt
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val attempt = Attempt(
                strokeCount = loaded.detail.strokeCount,
                // Le journal compte les erreurs de la carte : en écriture de mémoire, ce
                // sont les vérifications ratées.
                wrongStrokes = failedChecks,
                hintsUsed = hintsUsed,
                elapsedMillis = elapsed,
                failedChecks = failedChecks
            )
            if (mode.isPractice) {
                learning.recordPractice(loaded.card, rating, attempt, Instant.now())
            } else {
                learning.record(
                    card = loaded.card,
                    rating = rating,
                    attempt = attempt,
                    level = loaded.detail.level,
                    retention = settings.retention,
                    now = Instant.now()
                )
            }
            // Une carte oubliée revient en fin de séance plutôt que d'être perdue pour la journée.
            val plan = if (rating == Rating.AGAIN) planner.requeueFailed(current.plan, loaded.card) else current.plan
            _state.value = current.copy(
                plan = plan,
                index = current.index + 1,
                answered = current.answered + 1,
                correct = current.correct + if (rating != Rating.AGAIN) 1 else 0,
                secondsSpent = current.secondsSpent + (elapsed / 1000).toInt()
            )
            loadCurrent()
        }
    }

    /**
     * Note déduite de ce qui vient d'être mesuré. L'utilisateur ne s'auto-évalue plus : la
     * séance a compté les essais ratés, les indices et le temps, ce qui répond à la question
     * mieux qu'un jugement porté après coup sur son propre souvenir.
     */
    fun deducedRating(failedChecks: Int, hintsUsed: Int, revealed: Boolean): Rating {
        val loaded = _state.value.loaded ?: return Rating.GOOD
        val elapsed = System.currentTimeMillis() - cardStartedAt
        return GradeEstimator.estimate(
            Attempt(
                strokeCount = loaded.detail.strokeCount,
                wrongStrokes = failedChecks,
                hintsUsed = hintsUsed,
                elapsedMillis = elapsed,
                revealed = revealed,
                failedChecks = failedChecks
            )
        )
    }

    /** Intervalle qu'entraîne la note déduite, affiché en fin de carte. */
    fun previewDays(rating: Rating): Long {
        val loaded = _state.value.loaded ?: return 0
        val now = Instant.now()
        val base = LearningState(loaded.card.charId, loaded.card.skill, loaded.detail.level)
        val next = FsrsScheduler().review(base, rating, now)
        return java.time.Duration.between(now, next.dueAt).toDays().coerceAtLeast(1)
    }

    companion object {
        fun factory(mode: SessionMode): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                SessionViewModel(container.catalog, container.learning, container.settings, mode)
            }
        }
    }
}
