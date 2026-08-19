package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.StrokeVerdict
import fr.hanzicoach.ui.tonedPinyin

/** Étapes traversées par une carte de découverte : on regarde, on repasse, on écrit seul. */
private enum class DiscoveryStep { WATCH, TRACE, FREE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    onFinished: () -> Unit,
    viewModel: SessionViewModel = viewModel(factory = SessionViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
                        Text(
                            "${state.remaining} carte(s) restante(s)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onFinished) { Icon(Icons.Outlined.Close, "Quitter la séance") }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                state.finished -> SessionSummary(state, onFinished)
                state.loaded != null -> CardContent(state.loaded!!, viewModel)
            }
        }
    }
}

@Composable
private fun CardContent(loaded: LoadedCard, viewModel: SessionViewModel) {
    // Réinitialisé à chaque caractère : la clé porte l'identité de la carte.
    val key = loaded.card.charId + loaded.card.skill + loaded.card.phase
    var step by remember(key) { mutableStateOf(if (loaded.card.phase == Phase.DISCOVERY) DiscoveryStep.WATCH else DiscoveryStep.FREE) }
    var progress by remember(key) { mutableStateOf(StrokeProgress(0, loaded.detail.strokeCount, 0, 0)) }
    var revealed by remember(key) { mutableStateOf(false) }
    var totalWrong by remember(key) { mutableIntStateOf(0) }
    var totalHints by remember(key) { mutableIntStateOf(0) }

    val isDiscovery = loaded.card.phase == Phase.DISCOVERY
    // L'indice apparaît après deux échecs sur le même trait : assez pour laisser chercher,
    // pas assez pour laisser s'enliser.
    val showHint = progress.wrongStrokes >= 2 && !progress.isComplete

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)

        // En découverte et en vérification, le sens est visible : on apprend ou on confirme.
        // En révision d'écriture, il est le seul indice — sinon il n'y a rien à retrouver.
        val showAnswer = isDiscovery || revealed || loaded.card.skill != Skill.WRITING
        CharacterHeader(loaded, showAnswer)

        if (isDiscovery) {
            SingleChoiceSegmentedButtonRow {
                DiscoveryStep.entries.forEachIndexed { index, value ->
                    SegmentedButton(
                        selected = step == value,
                        onClick = { step = value },
                        shape = SegmentedButtonDefaults.itemShape(index, DiscoveryStep.entries.size)
                    ) {
                        Text(when (value) {
                            DiscoveryStep.WATCH -> "Regarder"
                            DiscoveryStep.TRACE -> "Repasser"
                            DiscoveryStep.FREE -> "Seul"
                        })
                    }
                }
            }
        }

        val awaitingInput = !(isDiscovery && step == DiscoveryStep.WATCH)

        StrokeCanvas(
            strokesJson = loaded.strokesJson,
            mediansJson = loaded.mediansJson,
            mode = when {
                isDiscovery && step == DiscoveryStep.WATCH -> GuideMode.ANIMATE
                isDiscovery && step == DiscoveryStep.TRACE -> GuideMode.TRACE
                showHint -> GuideMode.TRACE
                else -> GuideMode.BLANK
            },
            showHint = showHint,
            onProgress = { progress = it },
            modifier = Modifier.widthIn(max = 360.dp)
        )

        if (awaitingInput) VerdictMessage(progress.lastVerdict, progress)

        when {
            isDiscovery && step != DiscoveryStep.FREE ->
                Text(
                    if (step == DiscoveryStep.WATCH) "Observez l'ordre des traits, puis repassez dessus."
                    else "Repassez sur le modèle, trait par trait.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

            progress.isComplete || revealed -> GradingButtons(loaded, viewModel, progress, revealed) {
                totalWrong = progress.wrongStrokes
                totalHints = progress.hintsUsed
            }

            else -> TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }

        if (loaded.examples.isNotEmpty() && (isDiscovery || revealed || progress.isComplete)) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Mots courants", style = MaterialTheme.typography.labelLarge)
                loaded.examples.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun PhaseLabel(card: fr.hanzicoach.domain.Card) {
    val (label, container) = when (card.phase) {
        Phase.DISCOVERY -> "Nouveau caractère" to MaterialTheme.colorScheme.primaryContainer
        Phase.VERIFICATION -> "À confirmer" to MaterialTheme.colorScheme.tertiaryContainer
        Phase.REVIEW -> "Révision" to MaterialTheme.colorScheme.secondaryContainer
        Phase.RECOVERY -> "On y revient" to MaterialTheme.colorScheme.errorContainer
    }
    AssistChip(onClick = {}, label = { Text(label) }, colors = AssistChipDefaults.assistChipColors(containerColor = container))
}

@Composable
private fun CharacterHeader(loaded: LoadedCard, showAnswer: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showAnswer) {
            Text(loaded.detail.glyph, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(tonedPinyin(loaded.detail.pinyin), style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            // Au-delà de trois sens la carte devient illisible, et les suivants sont des
            // nuances que le dictionnaire donnera mieux que la révision.
            loaded.detail.meanings.split(';').filter { it.isNotBlank() }.take(3).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        loaded.detail.decomposition?.let {
            Text("Décomposition : $it  ·  Radical : ${loaded.detail.radical ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VerdictMessage(verdict: StrokeVerdict?, progress: StrokeProgress) {
    if (progress.isComplete) {
        Text("Caractère complet", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
        return
    }
    val message = when (verdict) {
        null, StrokeVerdict.Accepted -> "Trait ${progress.strokeIndex + 1} sur ${progress.total}"
        StrokeVerdict.WrongDirection -> "Ce trait se trace dans l'autre sens"
        is StrokeVerdict.WrongOrder -> "Bon trait, mais il vient plus tard"
        StrokeVerdict.TooFar -> "Pas tout à fait — regardez le point de départ"
    }
    val color = if (verdict == null || verdict == StrokeVerdict.Accepted)
        MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    Text(message, color = color, textAlign = TextAlign.Center)
}

/**
 * Les quatre boutons de notation, avec l'intervalle prévu affiché sur chacun. La note estimée
 * est mise en avant, mais rien n'est imposé : c'est l'utilisateur qui sait s'il s'est souvenu.
 */
@Composable
private fun GradingButtons(
    loaded: LoadedCard,
    viewModel: SessionViewModel,
    progress: StrokeProgress,
    revealed: Boolean,
    onAnswer: () -> Unit
) {
    val suggested = remember(loaded, progress.isComplete, revealed) {
        viewModel.suggestedRating(progress.wrongStrokes, progress.hintsUsed, revealed)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Vous en souveniez-vous ?", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Rating.AGAIN to "Encore",
                Rating.HARD to "Difficile",
                Rating.GOOD to "Bien",
                Rating.EASY to "Facile"
            ).forEach { (rating, label) ->
                val days = viewModel.previewDays(rating)
                val action = {
                    onAnswer()
                    viewModel.answer(rating, progress.wrongStrokes, progress.hintsUsed)
                }
                if (rating == suggested) {
                    Button(action, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                        GradeLabel(label, days)
                    }
                } else {
                    OutlinedButton(action, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                        GradeLabel(label, days)
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeLabel(label: String, days: Long) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    Text(if (days >= 30) "${days / 30} mois" else "$days j", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun SessionSummary(state: SessionUiState, onFinished: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
) {
    Icon(Icons.Outlined.Celebration, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(12.dp))
    Text(
        if (state.answered == 0) "Rien à réviser aujourd'hui" else "Séance terminée",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
    )
    if (state.answered > 0) {
        Spacer(Modifier.height(8.dp))
        Text("${state.correct} sur ${state.answered} retrouvés · ${state.secondsSpent / 60} min")
    }
    Spacer(Modifier.height(24.dp))
    Button(onFinished) { Text("Retour") }
}
