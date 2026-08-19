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
import fr.hanzicoach.domain.StrokeVerdict
import fr.hanzicoach.ui.tonedPinyin
import kotlinx.coroutines.delay

/**
 * Les deux temps d'une carte de découverte, enchaînés sans intervention : on repasse sur le
 * modèle, puis on écrit le caractère de mémoire.
 *
 * La V1 en faisait trois onglets à choisir soi-même — « Regarder », « Repasser », « Seul » —, si
 * bien qu'on pouvait valider un nouveau caractère sans jamais l'avoir écrit, et que rien
 * n'indiquait quand passer à la suite.
 */
private enum class DiscoveryStage { TRACE, FREE }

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
                state.loaded != null -> CardContent(state.loaded!!, state.index, viewModel)
            }
        }
    }
}

@Composable
private fun CardContent(loaded: LoadedCard, index: Int, viewModel: SessionViewModel) {
    // Réinitialisé à chaque carte : la clé porte le rang dans la séance, pas seulement
    // l'identité du caractère. Un rattrapage raté deux fois de suite reviendrait autrement avec
    // exactement la même clé, donc avec son tracé déjà complet et son bouton « Continuer ».
    val key = "$index:${loaded.card.charId}:${loaded.card.skill}:${loaded.card.phase}"
    val isDiscovery = loaded.card.phase == Phase.DISCOVERY

    var stage by remember(key) { mutableStateOf(if (isDiscovery) DiscoveryStage.TRACE else DiscoveryStage.FREE) }
    // Incrémenté à chaque nouvel essai sur le même caractère : c'est lui qui vide le canevas.
    var attempt by remember(key) { mutableIntStateOf(0) }
    var progress by remember(key) { mutableStateOf(StrokeProgress(0, loaded.detail.strokeCount, 0, 0)) }
    var revealed by remember(key) { mutableStateOf(false) }

    val tracing = stage == DiscoveryStage.TRACE

    // Les indices ne viennent qu'en écriture de mémoire, et par paliers : le point de départ du
    // trait attendu après deux échecs, le modèle entier après quatre. Montrer le modèle dès le
    // premier raté supprimerait l'effort de rappel, qui est précisément ce qui fait mémoriser.
    val showStartPoint = !tracing && !revealed && progress.wrongStrokes >= 2 && !progress.isComplete
    val showModel = revealed || (!tracing && progress.wrongStrokes >= 4)

    // Le passage du modèle à la mémoire est automatique : dès que le caractère est repassé en
    // entier, le canevas se vide et l'exercice reprend à blanc.
    LaunchedEffect(key, tracing, progress.isComplete) {
        if (tracing && progress.isComplete) {
            delay(TRACE_HANDOVER_MILLIS)
            progress = StrokeProgress(0, loaded.detail.strokeCount, 0, 0)
            attempt++
            stage = DiscoveryStage.FREE
        }
    }

    val answered = !tracing && (progress.isComplete || revealed)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)

        // Le caractère reste affiché pendant qu'on l'apprend, et disparaît dès qu'on le teste :
        // s'il est sous les yeux, l'écrire ne demande plus aucun rappel, et la note déduite de
        // la performance ne voudrait plus rien dire.
        CharacterHeader(loaded, showGlyph = tracing || answered)

        StrokeCanvas(
            strokesJson = loaded.strokesJson,
            mediansJson = loaded.mediansJson,
            mode = if (tracing || showModel) GuideMode.TRACE else GuideMode.BLANK,
            showHint = tracing || showStartPoint,
            onProgress = { progress = it },
            attemptKey = "$key#$attempt",
            modifier = Modifier.widthIn(max = 360.dp)
        )

        if (!answered) VerdictMessage(progress.lastVerdict, progress)

        when {
            tracing -> Instruction("Repassez sur le modèle, trait par trait. Le point orange indique où commencer.")

            answered -> Conclusion(loaded, viewModel, progress, revealed)

            else -> {
                Instruction(
                    if (isDiscovery) "À vous : écrivez le caractère de mémoire."
                    else "Écrivez le caractère de mémoire."
                )
                TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
            }
        }

        if (loaded.examples.isNotEmpty() && (tracing || answered)) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Mots courants", style = MaterialTheme.typography.labelLarge)
                loaded.examples.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

/** Le temps de voir le caractère se terminer avant que le canevas ne se vide. */
private const val TRACE_HANDOVER_MILLIS = 700L

@Composable
private fun Instruction(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    textAlign = TextAlign.Center,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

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
private fun CharacterHeader(loaded: LoadedCard, showGlyph: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showGlyph) {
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
 * Fin de carte : ce qui s'est passé, et le bouton qui fait avancer.
 *
 * La note FSRS n'est plus demandée. La V1 posait « Vous en souveniez-vous ? » et proposait
 * quatre boutons alors qu'elle venait de mesurer, trait par trait, la réponse à sa propre
 * question : traits ratés, indices consommés, temps passé. Elle est maintenant déduite.
 */
@Composable
private fun Conclusion(
    loaded: LoadedCard,
    viewModel: SessionViewModel,
    progress: StrokeProgress,
    revealed: Boolean
) {
    val rating = remember(loaded, progress.isComplete, progress.wrongStrokes, revealed) {
        viewModel.deducedRating(progress.wrongStrokes, progress.hintsUsed, revealed)
    }
    val (message, color) = when (rating) {
        Rating.AGAIN -> "À revoir — le caractère revient avant la fin de la séance." to MaterialTheme.colorScheme.error
        Rating.HARD -> "Retrouvé, mais avec de l'aide." to MaterialTheme.colorScheme.tertiary
        Rating.GOOD -> "Caractère complet, sans erreur." to MaterialTheme.colorScheme.secondary
        Rating.EASY -> "Sans la moindre hésitation." to MaterialTheme.colorScheme.secondary
    }
    val days = viewModel.previewDays(rating)

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(message, color = color, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            if (days >= 30) "Prochaine révision dans ${days / 30} mois" else "Prochaine révision dans $days j",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = { viewModel.answer(rating, progress.wrongStrokes, progress.hintsUsed) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) {
            Text("Continuer")
        }
    }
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
