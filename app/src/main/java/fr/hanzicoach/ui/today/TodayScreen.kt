package fr.hanzicoach.ui.today

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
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
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.PaceExplanation
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.GoalOutlook
import fr.hanzicoach.domain.Intensity
import fr.hanzicoach.domain.LevelProgression
import fr.hanzicoach.domain.LevelStatus
import fr.hanzicoach.domain.PaceReason
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.SessionBlock
import fr.hanzicoach.domain.SessionSplit
import fr.hanzicoach.ui.formatDelay
import fr.hanzicoach.ui.formatGoalDate
import fr.hanzicoach.ui.formatShortDate
import fr.hanzicoach.ui.formatWorkload
import fr.hanzicoach.ui.session.SessionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.roundToInt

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
                        "${((decision.accuracy ?: 0f) * 100).roundToInt()} % de réussite ces quinze " +
                        "derniers jours. Consolider passe avant d'ajouter."
                else -> null
            }
        }
}

class TodayViewModel(
    private val learning: LearningRepository,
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
                reviewCount = plan.countIn(Phase.REVIEW),
                verificationCount = plan.countIn(Phase.VERIFICATION),
                estimatedMinutes = (plan.estimatedSeconds + 59) / 60,
                budgetMinutes = settings.sessionMinutes,
                dailyBlocks = settings.sessionBlocks,
                answeredToday = learning.answeredToday(input.now),
                spentSeconds = composed.spentSeconds,
                remainingSeconds = plan.estimatedSeconds,
                knownCount = learning.knownItemCount(),
                block = composed.block,
                level = learning.levelStatus(input.targetLevel, settings.goalLevel),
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
                TodayViewModel(container.learning, container.settings)
            }
        }
    }
}

@Composable
fun TodayScreen(
    onStartSession: (SessionMode) -> Unit,
    onStartExam: (Int) -> Unit,
    viewModel: TodayViewModel = viewModel(factory = TodayViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Recalculé à chaque retour sur l'onglet, comme celui des progrès : la séance du jour a pu
    // changer entre-temps — un import de sauvegarde, notamment, remplace tout ce qu'elle compte.
    LaunchedEffect(Unit) { viewModel.refresh() }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("你好 !", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("HSK ${state.level.level}", style = MaterialTheme.typography.headlineMedium)
        LinearProgressIndicator({ state.level.ratio }, Modifier.fillMaxWidth())
        // Les deux moitiés du niveau, dites séparément : la barre les additionne, mais un niveau
        // se franchit sur les deux, et c'est celle qui traîne qu'on a besoin de voir.
        // Les trois exigences du niveau, dites séparément. La barre les additionne, mais le HSK
        // demande trois choses différentes — tracer, reconnaître, savoir le vocabulaire — et c'est
        // celle qui traîne qu'on a besoin de voir. La part « à écrire » disparaît quand le
        // standard n'en demande aucune : c'est le cas du HSK 1 pour qui ne vise pas plus haut, et
        // annoncer « 0 / 0 à écrire » se lirait comme une panne.
        Text(
            buildList {
                if (state.level.toWrite > 0) add("${state.level.written} / ${state.level.toWrite} à écrire")
                add("${state.level.read} / ${state.level.toRead} à lire")
                add("${state.level.validatedWords} / ${state.level.totalWords} mots")
            }.joinToString("  ·  ") + state.nextLevelNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        state.goal?.let { goal ->
            GoalCard(
                goal = goal,
                budgetMinutes = state.budgetMinutes,
                blocks = state.dailyBlocks,
                onPostpone = viewModel::postponeGoal,
                onLengthen = viewModel::lengthenSession,
                onRaiseIntensity = viewModel::raiseIntensity
            )
        }

        if (state.goalReached) state.goal?.let { ExamCard(it.goalLevel) { onStartExam(it.goalLevel) } }

        DailySessionCard(state, onStart = { onStartSession(SessionMode.DAILY) })

        FreeReviewCard(state, onStart = { onStartSession(SessionMode.PRACTICE) })

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric(state.newCount.toString(), "Nouveaux", Modifier.weight(1f))
            Metric(state.reviewCount.toString(), "À revoir", Modifier.weight(1f))
            Metric(state.verificationCount.toString(), "À confirmer", Modifier.weight(1f))
        }
    }
}

/**
 * L'objectif, et l'écart entre ce qu'il demande et ce que le rythme tient.
 *
 * Les deux nombres sont donnés côte à côte parce que ce sont deux grandeurs différentes et qu'on
 * ne peut pas les réconcilier en douce : « demandé » sort d'une division — ce qui reste, par les
 * jours qui restent —, « tenu » sort de la mesure du retard et des oublis. Les afficher l'un sur
 * l'autre est tout ce que l'application peut honnêtement faire ; choisir à la place de
 * l'utilisateur lequel a raison serait, dans un sens, lui promettre une date qu'elle ne tiendra
 * pas, et dans l'autre, lui faire une séance qu'il n'encaissera pas.
 *
 * Quand tout va bien, la carte se réduit à une ligne : un objectif dans les temps n'appelle
 * aucune décision, et trois boutons de remède permanents feraient douter d'un retard imaginaire.
 */
@Composable
private fun GoalCard(
    goal: GoalOutlook,
    budgetMinutes: Int,
    blocks: Int,
    onPostpone: (Long) -> Unit,
    onLengthen: (Int, Int) -> Unit,
    onRaiseIntensity: (Intensity) -> Unit
) {
    val late = !goal.onTrack && !goal.done
    val container =
        if (late) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant
    val onContainer =
        if (late) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Objectif HSK ${goal.goalLevel} — ${formatGoalDate(goal.goalEpochDay)}",
                style = MaterialTheme.typography.titleMedium
            )

            when {
                // Les phrases à trou, elles, continuent d'arriver : leur stock est sans fin et
                // elles n'entrent pas dans la progression de niveau. Annoncer « plus rien de
                // neuf » tout court démentait la séance juste en dessous, qui en proposait six.
                goal.done -> Text(
                    "Niveau acquis : plus aucun caractère ni mot nouveau ne sera introduit avant " +
                        "le HSK blanc. Les révisions continuent, et les phrases à trou avec.",
                    style = MaterialTheme.typography.bodySmall
                )

                !late -> Text(
                    "Dans ${formatDelay(goal.daysLeft)}, au rythme de ${goal.actualCharPace} " +
                        "caractère${if (goal.actualCharPace > 1) "s" else ""} par jour. " +
                        "Il reste ${formatWorkload(goal.remainingChars, goal.remainingWords)}.",
                    style = MaterialTheme.typography.bodySmall
                )

                else -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        GoalFigure("Demandé", goal.requiredCharPace)
                        GoalFigure("Tenu", goal.actualCharPace)
                    }
                    Text(
                        "À ce rythme, vous y seriez le ${formatGoalDate(goal.projectedEpochDay)}, " +
                            "soit ${goal.lateDays} jour${if (goal.lateDays > 1) "s" else ""} après " +
                            "la date visée.",
                        style = MaterialTheme.typography.bodySmall
                    )

                    // Seuls les remèdes qui soignent quelque chose sont offerts. Un objectif que
                    // le plafond d'intensité rend impossible ne se règle pas en allongeant la
                    // séance : proposer les trois boutons tout le temps aurait laissé appuyer sur
                    // celui qui ne changerait rien, et l'écart serait resté le même le lendemain.
                    Button(
                        onClick = { onPostpone(goal.projectedEpochDay) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Repousser au ${formatShortDate(goal.projectedEpochDay)}") }

                    if (goal.recommendedMinutes > budgetMinutes) {
                        // Un découpage déjà choisi est conservé ; sinon on propose celui qui
                        // ramène chaque bloc sous le seuil. Une demi-heure d'un coup n'est pas
                        // la même demande qu'une demi-heure en deux fois, et le bouton doit
                        // annoncer celle qu'il fait.
                        val proposed =
                            if (blocks > 1) blocks
                            else SessionSplit.recommendedBlocks(goal.recommendedMinutes)
                        OutlinedButton(
                            onClick = { onLengthen(goal.recommendedMinutes, proposed) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Allonger la séance : $budgetMinutes → ${goal.recommendedMinutes} min" +
                                    if (proposed > 1) ", en $proposed fois" else ""
                            )
                        }
                    }

                    goal.suggestedIntensity?.let { intensity ->
                        OutlinedButton(
                            onClick = { onRaiseIntensity(intensity) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Passer en intensité ${intensityWord(intensity)}") }
                    }

                    if (!goal.reachable) Text(
                        "Même au maximum, cette date ne peut plus être tenue : c'est la date " +
                            "qu'il faut déplacer.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalFigure(label: String, value: Int) = Column {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Text(
        "$value / jour",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )
}

private fun intensityWord(intensity: Intensity) = when (intensity) {
    Intensity.PRUDENT -> "prudente"
    Intensity.NORMAL -> "normale"
    Intensity.SOUTENU -> "soutenue"
}

/**
 * Le HSK blanc, offert dès que le niveau visé est acquis.
 *
 * Il apparaît là et pas ailleurs parce que c'est là qu'on vient chaque jour, et parce qu'il
 * remplace quelque chose : à partir de ce moment la séance du jour n'introduit plus rien, et une
 * carte qui n'annonce que des révisions a besoin de dire vers quoi elle mène.
 */
@Composable
private fun ExamCard(level: Int, onStart: () -> Unit) = Card(
    colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    ),
    modifier = Modifier.fillMaxWidth()
) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("HSK $level blanc", style = MaterialTheme.typography.titleMedium)
        Text(
            "Trente questions de compréhension écrite, vingt minutes, sans correction avant la " +
                "remise. Il ne compte pas dans vos révisions : il ne fait que constater.",
            style = MaterialTheme.typography.bodySmall
        )
        Button(onStart, Modifier.fillMaxWidth().heightIn(min = 46.dp)) { Text("Passer l'examen") }
    }
}

/**
 * La séance du jour, dans l'un de ses trois états : à faire, terminée, ou sans objet.
 *
 * Terminée, la carte change de couleur et perd son bouton plutôt que d'afficher un « Commencer »
 * grisé : la journée s'est bien passée, ce n'est pas un blocage. Ce qui reste possible se trouve
 * juste en dessous, dans la révision libre.
 */
@Composable
private fun DailySessionCard(state: TodayUiState, onStart: () -> Unit) {
    val done = state.doneForToday
    val container =
        if (done) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val onContainer =
        if (done) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer

    ElevatedCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = container)
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(
                if (done) Icons.Outlined.CheckCircle else Icons.Outlined.LocalFireDepartment,
                null,
                Modifier.size(30.dp),
                tint = if (done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            )
            Text(
                if (done) "Séance terminée" else "Séance du jour",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                when {
                    state.hasWork -> buildString {
                        val parts = buildList {
                            if (state.newCount > 0) add("${state.newCount} nouveau${if (state.newCount > 1) "x" else ""}")
                            if (state.reviewCount > 0) add("${state.reviewCount} révision${if (state.reviewCount > 1) "s" else ""}")
                            if (state.verificationCount > 0) add("${state.verificationCount} à confirmer")
                        }
                        append(parts.joinToString(" · "))
                        append("  ·  ~${state.estimatedMinutes} min")
                        // La séance reprise n'annonce que ce qu'il lui reste : le budget du jour
                        // est entamé, et le dire évite de croire la séance repartie de zéro.
                        if (state.answeredToday > 0) append(" restantes")
                    }
                    done -> "${state.answeredToday} carte${if (state.answeredToday > 1) "s" else ""} " +
                        "travaillée${if (state.answeredToday > 1) "s" else ""} aujourd'hui. " +
                        "Le programme reprend demain."
                    else -> "Tout est à jour. Revenez demain."
                },
                color = onContainer
            )
            // L'avancement de la journée, en toutes lettres et en barre : « il en reste douze »
            // ne dit pas si l'on est au début ou à la fin, et c'est pourtant la seule question
            // qu'on se pose en cours de séance.
            if (state.hasSession) {
                LinearProgressIndicator(
                    { state.sessionRatio },
                    Modifier.fillMaxWidth().height(8.dp),
                    color = if (done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    trackColor = onContainer.copy(alpha = .22f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
                Text(
                    "${state.sessionPercent} % de la séance du jour",
                    style = MaterialTheme.typography.bodySmall,
                    color = onContainer
                )
            }
            // Le découpage se dit ici, sous l'avancement du jour et au-dessus du bouton : c'est
            // exactement entre ce que la journée demande et ce que ce geste-ci en ouvre.
            state.block?.takeIf { state.splitDay }?.let { block ->
                Text(
                    if (block.hasLater)
                        "En ${block.count} fois : le bloc ${block.number} prend " +
                            "~${block.estimatedMinutes} min, et les ~${block.laterMinutes} min " +
                            "qui suivent attendront le moment qui vous ira."
                    else "Dernier bloc de la journée : ~${block.estimatedMinutes} min, et le " +
                        "programme reprend demain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = onContainer
                )
            }
            state.paceNote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = onContainer)
            }
            if (state.shorterThanBudget) Text(
                "C'est tout ce que le programme a à proposer aujourd'hui : vos " +
                    "${state.budgetMinutes} min sont un plafond, pas un quota à remplir. " +
                    "La révision libre prend le relais si vous voulez continuer.",
                style = MaterialTheme.typography.bodySmall,
                color = onContainer
            )
            // Le bouton disparaît quand il n'y a plus rien à faire : un bouton grisé donne
            // l'impression d'une porte fermée, alors que la journée est simplement finie.
            if (state.hasWork) {
                Button(onStart, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    val block = state.block?.takeIf { state.splitDay }
                    Text(
                        when {
                            block != null -> "Commencer le bloc ${block.number}"
                            state.answeredToday > 0 -> "Reprendre"
                            else -> "Commencer"
                        }
                    )
                }
            }
        }
    }
}

/**
 * La révision libre : autant de séances qu'on veut, sur ce qu'on connaît déjà.
 *
 * Elle est délibérément présentée comme secondaire — carte sobre, bouton contour — parce qu'elle
 * ne fait pas avancer le programme. Le dire explicitement évite qu'on la prenne pour un raccourci
 * vers le niveau suivant.
 */
@Composable
private fun FreeReviewCard(state: TodayUiState, onStart: () -> Unit) = OutlinedCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Révision libre", style = MaterialTheme.typography.titleMedium)
        Text(
            if (state.canPractise)
                "Reprenez tout ce que vous avez déjà rencontré — tracé, sens, prononciation, " +
                    "phrases à trou —, les plus difficiles d'abord. Sans effet sur votre " +
                    "progression ni sur vos échéances."
            else "Rien à reprendre pour l'instant : commencez par une séance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onStart,
            enabled = state.canPractise,
            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
        ) {
            Icon(Icons.Outlined.Refresh, null)
            Spacer(Modifier.width(8.dp))
            Text("Réviser librement")
        }
    }
}

@Composable
private fun Metric(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) {
    Column(Modifier.padding(14.dp)) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
