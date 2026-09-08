package fr.hanzicoach.ui.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import fr.hanzicoach.data.ExamRecord
import fr.hanzicoach.data.LearningRepository
import fr.hanzicoach.data.SettingsRepository
import fr.hanzicoach.data.catalog.CatalogDao
import fr.hanzicoach.data.progress.LearningStateEntity
import fr.hanzicoach.data.progress.ProgressDao
import fr.hanzicoach.data.toDomain
import fr.hanzicoach.domain.HskDemand
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.LearningState
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Skill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class DayLoad(val date: LocalDate, val count: Int)

/**
 * Un objet qui résiste, prêt à être montré.
 *
 * Le couple (objet, compétence) et non l'objet seul : on peut savoir tracer un caractère sans en
 * retrouver le ton, et dire « 候 est difficile » sans dire en quoi n'aide personne.
 */
data class Difficulty(
    val itemId: String,
    val label: String,
    val skill: Skill,
    val lapses: Int,
    /** La fiche de détail ne sait montrer qu'un caractère ; les mots et phrases ne s'ouvrent pas. */
    val openable: Boolean
)

data class ProgressUiState(
    val loading: Boolean = true,
    val mastered: Int = 0,
    val learning: Int = 0,
    val struggling: Int = 0,
    val streakDays: Int = 0,
    val minutesStudied: Int = 0,
    val accuracy: Int = 0,
    val activity: List<DayLoad> = emptyList(),
    val forecast: List<DayLoad> = emptyList(),
    val byLevel: Map<Int, Pair<Int, Int>> = emptyMap(),
    val resisting: List<Difficulty> = emptyList(),
    /** Les HSK blancs déjà passés, du plus récent au plus ancien. */
    val exams: List<ExamRecord> = emptyList()
)

class ProgressViewModel(
    private val progress: ProgressDao,
    private val catalog: CatalogDao,
    private val learning: LearningRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val today = now.atZone(zone).toLocalDate()

            val states = progress.listStates()
            val events = progress.listEvents()

            // Ce que le standard exige de chaque caractère, relevé une fois : les états de
            // progression ne le portent pas, et juger sur l'écriture seule laissait à jamais « en
            // cours » les caractères que le HSK ne fait que lire — 151 sur 246 au seul HSK 1.
            val demandsWriting = catalog
                .writeDemandedIds(HskDemand.horizon(settingsRepository.settings.first().goalLevel))
                .toSet()
            fun acquisitionOf(row: LearningStateEntity): Boolean {
                val demanded = if (row.itemId in demandsWriting) Skill.WRITING else Skill.RECOGNITION
                return row.skill in HskDemand.satisfiedBy(demanded).map { it.name }
            }

            val acquisition = states.filter { it.itemType == ItemType.CHARACTER.name && acquisitionOf(it) }
            val mastered = acquisition
                .filter { it.stabilityDays >= LearningState.MASTERED_STABILITY_DAYS }
                .map { it.itemId }.distinct().size
            // « Difficiles » compte ce qui l'est encore, pas ce qui l'a été : un oubli ne se
            // rattrape jamais dans le compteur de FSRS (voir [LearningState.struggling]). Le
            // compteur et la liste qui le détaille lisent donc la même règle, sur les mêmes états.
            //
            // La dernière réponse donnée à chaque couple (objet, compétence) se relève une fois,
            // sur le journal déjà chargé : c'est elle qui décide de la difficulté, et la grille des
            // caractères la lit de son côté par [ProgressDao.masteryForLevel]. La révision libre en
            // est exclue là-bas comme ici — s'entraîner n'est pas être interrogé.
            val missed = events
                .filterNot { it.phase == Phase.PRACTICE.name }
                .associateBy({ it.itemId to it.skill }, { !it.success })
            val progression = states.map { it.toDomain() }
            val inTrouble = progression.filter { it.struggling(missed[it.itemId to it.skill.name] == true) }
            val struggling = inTrouble.map { it.itemId }.distinct().size

            // Le compteur « Difficiles » existait, mais ne menait nulle part : il annonçait un
            // nombre sans jamais dire lesquels, alors que c'est la seule chose qu'on veuille en
            // faire. L'ordre suit la même fragilité que celle dont la révision libre tire le sien,
            // sans quoi la carte annoncée ici comme la plus fragile ne serait pas celle que la
            // révision libre pose en premier.
            val resisting = resisting(inTrouble, now)

            // Série : on remonte les jours consécutifs d'activité depuis aujourd'hui.
            val activeDays = events.map { Instant.ofEpochMilli(it.reviewedAt).atZone(zone).toLocalDate() }.toSet()
            var streak = 0
            while (today.minusDays(streak.toLong()) in activeDays) streak++

            val activity = (13 downTo 0).map { offset ->
                val day = today.minusDays(offset.toLong())
                DayLoad(day, events.count { Instant.ofEpochMilli(it.reviewedAt).atZone(zone).toLocalDate() == day })
            }

            // Prévision de charge : combien de cartes arrivent à échéance chaque jour à venir.
            // C'est l'information qui manque le plus dans les applications de révision — elle
            // permet d'anticiper un pic plutôt que de le subir.
            val forecast = (0..29).map { offset ->
                val day = today.plusDays(offset.toLong())
                DayLoad(day, states.count {
                    Instant.ofEpochMilli(it.dueEpochMillis).atZone(zone).toLocalDate() == day
                })
            }

            // Ce tableau se lit comme l'avancement d'un niveau HSK, celui-là même que
            // `countValidatedForLevel` arbitre : il ne compte donc que des caractères. Y laisser
            // entrer les mots et les phrases afficherait un avancement que le passage de niveau
            // ne reconnaîtrait pas.
            val byLevel = states.filter { it.itemType == ItemType.CHARACTER.name }
                .groupBy { it.level }.mapValues { (_, rows) ->
                    val ids = rows.map { it.itemId }.distinct().size
                    val done = rows.filter {
                        acquisitionOf(it) && it.stabilityDays >= LearningState.MASTERED_STABILITY_DAYS
                    }.map { it.itemId }.distinct().size
                    done to ids
                }

            _state.value = ProgressUiState(
                loading = false,
                mastered = mastered,
                learning = acquisition.map { it.itemId }.distinct().size - mastered,
                struggling = struggling,
                streakDays = streak,
                minutesStudied = (events.sumOf { it.durationMillis } / 60_000).toInt(),
                accuracy = if (events.isEmpty()) 0 else events.count { it.success } * 100 / events.size,
                activity = activity,
                forecast = forecast,
                byLevel = byLevel,
                resisting = resisting,
                exams = learning.examHistory()
            )
        }
    }

    /**
     * Les objets qui résistent, les plus fragiles d'abord, avec de quoi les écrire à l'écran.
     *
     * Le tri de ce qui est en difficulté est fait par l'appelant, qui l'a déjà relevé pour son
     * compteur : les laisser diverger annoncerait un nombre que la liste ne détaillerait pas.
     *
     * Les états de progression ne portent aucun texte — les deux bases sont séparées —, donc le
     * catalogue est relu, mais seulement pour la dizaine de lignes montrées.
     */
    private suspend fun resisting(inTrouble: List<LearningState>, now: Instant): List<Difficulty> {
        val worst = inTrouble
            .sortedByDescending { it.fragility(now) }
            .take(SHOWN)
        if (worst.isEmpty()) return emptyList()
        val labels = buildMap {
            worst.filter { it.itemType == ItemType.CHARACTER }.map { it.itemId }
                .takeIf { it.isNotEmpty() }
                ?.let { catalog.labelsForCharacters(it).forEach { row -> put(row.id, row.label) } }
            worst.filter { it.itemType == ItemType.WORD }.map { it.itemId }
                .takeIf { it.isNotEmpty() }
                ?.let { catalog.labelsForWords(it).forEach { row -> put(row.id, row.label) } }
        }
        return worst.map {
            Difficulty(
                itemId = it.itemId,
                // Une phrase n'a pas de vignette qui tienne sur une ligne, et son identifiant ne
                // dirait rien : elle s'annonce par ce qu'elle est.
                label = labels[it.itemId] ?: "Phrase",
                skill = it.skill,
                lapses = it.lapses,
                openable = it.itemType == ItemType.CHARACTER && labels.containsKey(it.itemId)
            )
        }
    }

    companion object {
        /**
         * Une liste, pas un inventaire. Au-delà d'une dizaine, on ne lit plus : on constate un
         * chiffre, ce que la statistique juste au-dessus dit déjà mieux.
         */
        private const val SHOWN = 10

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as HanziCoachApp).container
                ProgressViewModel(
                    container.progress, container.catalog, container.learning, container.settings
                )
            }
        }
    }
}

@Composable
fun ProgressScreen(
    onOpenCharacter: (String) -> Unit,
    viewModel: ProgressViewModel = viewModel(factory = ProgressViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text("Votre progression", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(state.mastered.toString(), "Maîtrisés", Modifier.weight(1f))
            Stat(state.learning.toString(), "En cours", Modifier.weight(1f))
            Stat("${state.streakDays} j", "Série", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("${state.accuracy} %", "Réussite", Modifier.weight(1f))
            Stat("${state.minutesStudied} min", "Étude", Modifier.weight(1f))
            Stat(state.struggling.toString(), "Difficiles", Modifier.weight(1f))
        }

        if (state.resisting.isNotEmpty()) {
            Section("Ce qui résiste") {
                Text(
                    "Ce qui rechute le plus souvent. À partir de quatre oublis, la séance cesse " +
                        "de le retester à sec et le reprend depuis le début, modèle à l'appui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.resisting.forEach { DifficultyRow(it, onOpenCharacter) }
            }
        }

        Section("Activité des 14 derniers jours") {
            Chart(
                days = state.activity,
                color = MaterialTheme.colorScheme.primary,
                // Une lettre par jour : c'est peu, mais c'est ce qui fait voir le creux du
                // week-end, la seule régularité qu'on lise vraiment sur quatorze jours.
                labelFor = { _, date -> dayInitial(date) },
                caption = { days ->
                    "${days.sumOf { it.count }} révisions, ${perDay(days)} par jour en moyenne " +
                        "(trait pointillé)."
                }
            )
        }

        Section("Charge de révision à venir (30 jours)") {
            Chart(
                days = state.forecast,
                color = MaterialTheme.colorScheme.secondary,
                labelFor = { index, date ->
                    when {
                        index == 0 -> "auj."
                        index % 7 == 0 -> "${date.dayOfMonth}/${date.monthValue}"
                        else -> null
                    }
                },
                caption = { days ->
                    val peak = days.maxBy { it.count }
                    "${days.sumOf { it.count }} cartes attendues, ${perDay(days)} par jour en " +
                        "moyenne. Pic de ${peak.count} le ${shortDate(peak.date)} — l'anticiper " +
                        "permet d'alléger les nouveaux caractères avant qu'il n'arrive."
                }
            )
        }

        if (state.byLevel.isNotEmpty()) {
            Section("Maîtrise par niveau") {
                state.byLevel.toSortedMap().forEach { (level, pair) ->
                    val (done, total) = pair
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("HSK $level · $done / $total", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(
                            progress = { if (total == 0) 0f else done.toFloat() / total },
                            modifier = Modifier.fillMaxWidth(),
                            // La piste par défaut est verte dans ce thème : une barre à zéro
                            // semblait pleine. Le gris neutre qui la remplaçait était écrit en
                            // dur, et virait au trait blanc éclatant sur fond sombre.
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            drawStopIndicator = {}
                        )
                    }
                }
            }
        }

        ExamHistory(state.exams)

        BackupSection(onImported = viewModel::refresh)
    }
}

/**
 * Une ligne de la liste des difficultés.
 *
 * Un caractère s'ouvre — sa fiche montre le tracé animé, les mots qui l'emploient et l'état de
 * chaque compétence, c'est-à-dire exactement ce qu'on vient chercher après avoir lu qu'il
 * résiste. Un mot ou une phrase se lisent sans s'ouvrir : la fiche ne sait pas les montrer, et
 * une ligne qui ne réagit pas au doigt vaut mieux qu'une qui ouvre un écran vide.
 */
@Composable
private fun DifficultyRow(difficulty: Difficulty, onOpen: (String) -> Unit) = OutlinedCard(
    Modifier.fillMaxWidth().let {
        if (difficulty.openable) it.clickable { onOpen(difficulty.itemId) } else it
    }
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(difficulty.label, fontSize = 26.sp, maxLines = 1)
        Text(skillLabel(difficulty.skill), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(
            "${difficulty.lapses} oubli${if (difficulty.lapses > 1) "s" else ""}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

private fun skillLabel(skill: Skill) = when (skill) {
    Skill.RECOGNITION -> "Reconnaissance"
    Skill.WRITING -> "Écriture"
    Skill.TONE -> "Prononciation"
    Skill.WORD_PRODUCTION -> "Vocabulaire"
    Skill.CLOZE -> "Phrase à trou"
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) = OutlinedCard(modifier) {
    Column(Modifier.padding(12.dp)) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

/**
 * Un graphique et sa légende, ou la phrase qui dit qu'il n'y a rien à montrer.
 *
 * La légende est calculée depuis les mêmes jours que le dessin : elle donne ce que celui-ci ne
 * peut pas donner à l'œil — un total, une moyenne, la date d'un pic — au lieu de le paraphraser.
 */
@Composable
private fun Chart(
    days: List<DayLoad>,
    color: Color,
    labelFor: (Int, LocalDate) -> String?,
    caption: (List<DayLoad>) -> String
) {
    // Un graphique tout à zéro n'est qu'un grand blanc : mieux vaut le dire.
    if (days.all { it.count == 0 }) {
        Text(
            "Aucune donnée pour l'instant.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        return
    }
    DayChart(days = days, color = color, labelFor = labelFor)
    Text(
        caption(days),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * Les HSK blancs déjà passés.
 *
 * Un examen blanc ne vaut que comparé aux précédents : un 62 sur 100 ne dit rien tout seul, et
 * beaucoup après un 48 il y a trois semaines. La liste est donc gardée entière plutôt que réduite
 * au dernier score.
 */
@Composable
private fun ExamHistory(records: List<ExamRecord>) {
    if (records.isEmpty()) return
    val zone = remember { ZoneId.systemDefault() }
    val formatter = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH) }

    Section("HSK blancs") {
        records.forEach { record ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("HSK ${record.level}", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        record.takenAt.atZone(zone).toLocalDate().format(formatter),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${record.score} / 100",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (record.passed) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
