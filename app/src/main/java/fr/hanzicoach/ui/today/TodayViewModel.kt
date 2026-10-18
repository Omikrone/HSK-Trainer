package fr.hanzicoach.ui.today

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.hanzicoach.HanziCoachApp
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.PaceExplanation
import fr.hanzicoach.data.ProgressionRepository
import fr.hanzicoach.data.ReviewRecorder
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.GoalOutlook
import fr.hanzicoach.domain.Intensity
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.LevelStatus
import fr.hanzicoach.domain.PaceReason
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.SessionBlock
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class TodayUiState(
    val loading: Boolean = true,
    val newCount: Int = 0,
    val reviewCount: Int = 0,
    val verificationCount: Int = 0,
    val estimatedMinutes: Int = 0,
    /** Durée de séance demandée dans les réglages : un plafond, pas un objectif à remplir. */
    val budgetMinutes: Int = 0,
    /** Découpage demandé dans les réglages, déjà borné à ce que la durée permet. */
    val dailyBlocks: Int = 1,
    /** Cartes de la séance du jour déjà répondues, révision libre exclue. */
    val answeredToday: Int = 0,
    /**
     * Temps déjà passé dans la séance du jour et temps qu'il lui reste, en secondes estimées.
     *
     * Les deux ensemble font la séance entière, ce qui donne l'avancement du jour. Le compte se
     * fait en temps et non en cartes parce que c'est le temps qui borne la séance : cinq
     * reconnaissances et cinq tracés de mémoire, ce sont dix cartes et deux minutes d'écart.
     */
    val spentSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    /** Objets déjà rencontrés : ce que la révision libre peut rejouer. */
    val knownCount: Int = 0,
    /**
     * Le bloc du jour qu'ouvrirait le bouton « Commencer », ou `null` avant chargement.
     *
     * La carte continue de décrire la **journée** — c'est bien la séance du jour qu'on regarde,
     * avec son avancement et son reste —, mais le bouton, lui, n'en ouvre qu'un morceau. Le dire
     * était nécessaire : annoncer trente minutes puis s'arrêter au bout de dix se serait lu comme
     * une séance amputée.
     */
    val block: SessionBlock? = null,
    /** Niveau HSK en cours et son avancement : il n'est pas choisi, il se franchit. */
    val level: LevelStatus = LevelStatus(1, 0, 0, 0, 0),
    /** Les rythmes du jour et ce qui les a décidés, ou `null` tant qu'ils ne sont pas chargés. */
    val pace: PaceExplanation? = null,
    /** L'objectif et son écart au rythme tenu, ou `null` si aucun objectif n'a été fixé. */
    val goal: GoalOutlook? = null
) {
    /**
     * Le niveau visé est acquis : il n'y a plus rien à introduire, seulement à consolider.
     *
     * Il faut le dire, et pas seulement le constater : la découverte s'arrête net à cause du
     * plafond de l'objectif, et une séance qui n'annonce soudain plus aucune nouveauté se lit
     * exactement comme la panne que `paceNote` s'emploie déjà à écarter ailleurs.
     */
    val goalReached: Boolean get() = goal?.done == true

    /**
     * Ce qui vient après le niveau courant, quand quelque chose vient après.
     *
     * Annoncer « ensuite HSK 2 » sous un objectif fixé au HSK 1 promettait exactement ce que le
     * plafond de l'objectif interdit : le niveau suivant ne s'ouvrira pas tout seul, il attend
     * que le HSK blanc soit passé et qu'un nouvel objectif soit pris.
     */
    val nextLevelNote: String
        get() = when {
            goal != null && level.level >= goal.goalLevel -> "  ·  niveau visé"
            level.level < LevelProgression.LAST_LEVEL -> "  ·  ensuite HSK ${level.level + 1}"
            else -> ""
        }
    val hasWork: Boolean get() = newCount + reviewCount + verificationCount > 0

    /**
     * La séance du jour est nettement plus courte que la durée demandée.
     *
     * Le cas est normal et fréquent — l'oubli ne réclame pas tous les jours autant de temps qu'on
     * en offre, les quotas de nouveautés sont journaliers, et les déclarations du triage sont
     * étalées exprès sur plusieurs semaines — mais il se lit comme une panne : on a réglé vingt
     * minutes et on en voit six. Le dire évite la question.
     */
    val shorterThanBudget: Boolean get() = hasWork && estimatedMinutes + 2 <= budgetMinutes

    /**
     * La séance du jour est faite. À distinguer d'une journée sans rien à faire : dans un cas on
     * a travaillé, dans l'autre le programme n'avait rien à proposer.
     */
    val doneForToday: Boolean get() = !hasWork && answeredToday > 0

    /** La journée se fait en plusieurs fois, et il reste plus d'un bloc à faire. */
    val splitDay: Boolean get() = hasWork && block?.split == true

    /** La révision libre a besoin d'un stock : sans rien de connu, elle n'a rien à montrer. */
    val canPractise: Boolean get() = knownCount > 0

    /** Part de la séance du jour déjà faite, entre 0 et 1. */
    val sessionRatio: Float
        get() = (spentSeconds + remainingSeconds).let { total ->
            if (total <= 0) 0f else spentSeconds.toFloat() / total
        }

    val sessionPercent: Int get() = (sessionRatio * 100).roundToInt()

    /**
     * Une séance du jour existe : il y reste à faire, ou il y a été fait. Une journée sans rien
     * à travailler n'a pas d'avancement à montrer — une barre vide s'y lirait comme un retard.
     */
    val hasSession: Boolean get() = spentSeconds + remainingSeconds > 0

    /**
     * Pourquoi il y a moins de nouveautés que d'habitude, quand c'est le cas.
     *
     * Le rythme se règle seul, et un rythme qui se règle seul sans rien dire se lit comme une
     * panne : on voit trois nouveautés là où on en voyait huit, et rien n'indique que c'est
     * délibéré. On ne parle donc que des deux cas où le rythme est bridé — les deux qui pourraient
     * inquiéter. Qu'il tienne ou qu'il monte n'appelle aucune explication.
     */
    val paceNote: String?
        get() {
            val decision = pace?.characters ?: return null
            return when (decision.reason) {
                PaceReason.BACKLOG ->
                    "Rythme tenu à ${pace.charPace} nouveau${if (pace.charPace > 1) "x" else ""} " +
                        "caractère${if (pace.charPace > 1) "s" else ""} par jour : vos révisions en " +
                        "retard occupent ${(decision.load * 100).roundToInt()} % d'une séance. " +
                        "Il remontera de lui-même dès qu'elles seront rattrapées."
                PaceReason.ERRORS ->
                    "Rythme tenu à ${pace.charPace} nouveau${if (pace.charPace > 1) "x" else ""} " +
                        "caractère${if (pace.charPace > 1) "s" else ""} par jour : " +
                        "${((decision.accuracy ?: 0f) * 100).roundToInt()} % de réussite ces quatorze " +
                        "derniers jours. Consolider passe avant d'ajouter."
                else -> null
            }
        }
}

class TodayViewModel(
    private val learning: LearningRepository,
    private val progression: ProgressionRepository,
    private val recorder: ReviewRecorder,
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
            val day = learning.openDay(settings, Instant.now())
            val input = day.input
            // La même composition que celle que la séance servira, et non une seconde faite ici :
            // le bloc annoncé sur le bouton est alors forcément celui qui s'ouvrira (voir
            // [DailySessionPlanner.composeDay]).
            val composed = planner.composeDay(input, settings.sessionBlocks)
            val plan = composed.plan
            _state.value = TodayUiState(
                loading = false,
                newCount = plan.countIn(Phase.DISCOVERY),
                // Les rattrapages et les ré-enseignements sont des révisions comme les autres pour
                // qui lit l'accueil. Ignorés, une journée où il ne restait qu'eux se disait
                // terminée, sans bouton pour les faire.
                reviewCount = plan.countIn(Phase.REVIEW) + plan.countIn(Phase.RECOVERY) +
                    plan.countIn(Phase.RELEARNING),
                verificationCount = plan.countIn(Phase.VERIFICATION),
                estimatedMinutes = (plan.estimatedSeconds + 59) / 60,
                budgetMinutes = settings.sessionMinutes,
                dailyBlocks = settings.sessionBlocks,
                answeredToday = recorder.answeredToday(input.now),
                spentSeconds = composed.spentSeconds,
                remainingSeconds = plan.estimatedSeconds,
                knownCount = recorder.knownItemCount(),
                block = composed.block,
                level = progression.levelStatus(input.targetLevel, settings.goalLevel),
                pace = day.pace,
                // Lu dans le plan du jour, et non redemandé : c'est le même rythme et les
                // mêmes réglages que ceux qui viennent de composer la séance affichée juste en
                // dessous.
                goal = day.goal
            )
        }
    }

    /**
     * Les trois seuls leviers qui changent quelque chose quand la date ne tient plus.
     *
     * Aucun ne touche à `charPace` : ce rythme-là appartient à `PaceController`, qui le mesure.
     * Ce sont les données du problème qu'on déplace — l'échéance, le temps qu'on y consacre, la
     * tolérance au retard — jamais sa conclusion. Une date qui commanderait directement le nombre
     * de nouveautés du jour rouvrirait le mur que la régulation existe pour éviter.
     */
    fun postponeGoal(epochDay: Long) = writeSettings { it.copy(goalEpochDay = epochDay) }

    /**
     * Allonge la séance, et pose du même coup le découpage annoncé sur le bouton.
     *
     * Les deux vont ensemble et ne se séparent pas : la durée recommandée par l'objectif dépasse
     * volontiers la demi-heure, et l'accorder sans rien dire de plus revenait à demander une
     * demi-heure d'affilée à quelqu'un qui n'a peut-être que des quarts d'heure. Le bouton dit ce
     * qu'il fait — « en 2 fois » — et ce réglage-ci l'accompagne.
     */
    fun lengthenSession(minutes: Int, blocks: Int) =
        writeSettings { it.copy(sessionMinutes = minutes, dailyBlocks = blocks) }

    /**
     * Lève le plafond d'intensité, sans rejuger la journée en cours.
     *
     * Le bouton relève le plafond, il n'achète pas un cran : le rythme continue de monter d'un
     * par jour, à la première ouverture du lendemain. Ce que l'écran montre tout de suite, c'est
     * l'objectif recalculé — c'est bien ce que ce bouton-ci sert à débloquer, et c'est ce que la
     * carte affiche juste au-dessus.
     */
    fun raiseIntensity(intensity: Intensity) = writeSettings { it.copy(intensity = intensity) }

    private fun writeSettings(change: (fr.hanzicoach.data.UserSettings) -> fr.hanzicoach.data.UserSettings) {
        viewModelScope.launch {
            // Relecture avant écriture : `update` prend un objet complet, et deux réglages
            // changés coup sur coup partiraient sinon de la même copie.
            val settings = settingsRepository.settings.first()
            settingsRepository.update(change(settings))
            refresh()
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                TodayViewModel(container.learning, container.progression, container.recorder, container.settings)
            }
        }
    }
}
