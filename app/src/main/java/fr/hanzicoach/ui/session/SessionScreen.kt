package fr.hanzicoach.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.tonedPinyin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    onFinished: () -> Unit,
    mode: SessionMode = SessionMode.DAILY,
    /**
     * Numéro du lancement, incrémenté à chaque départ depuis « Aujourd'hui ». Le ViewModel vit
     * dans le magasin de l'activité et survit donc à cet écran : c'est lui qui décide, à partir
     * de ce numéro, s'il faut recomposer une séance ou reprendre celle qui était en cours. Sans
     * cela la deuxième séance de la journée rouvrirait la première, son plan épuisé et son
     * résumé déjà affiché.
     *
     * La clé, elle, ne porte que le mode : séance du jour, « Encore 5 min » et entraînement ne
     * partagent pas leur état, mais chacun garde un seul ViewModel quel que soit le nombre de
     * lancements.
     */
    runId: Int = 0,
    viewModel: SessionViewModel = viewModel(
        key = mode.name,
        factory = SessionViewModel.factory(mode)
    )
) {
    LaunchedEffect(viewModel, runId) { viewModel.start(runId) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Tant qu'une carte est à l'écran, la croix et le retour du téléphone demandent d'abord
    // confirmation : un geste de retour involontaire, en plein tracé, ne doit pas couper la
    // séance. Pendant le chargement et sur l'écran de fin, il n'y a rien à interrompre.
    var quitting by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        if (state.loading || state.finished) {
            onFinished()
        } else {
            quitting = true
        }
    }
    BackHandler(onBack = leave)

    Scaffold(
        topBar = {
            // L'écran de fin n'a plus de progression à montrer : il garde toute la place.
            if (!state.finished) {
                TopAppBar(
                    title = {
                        Row(
                            Modifier.fillMaxWidth().padding(end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LinearProgressIndicator({ state.progress }, Modifier.weight(1f))
                            if (!state.loading) {
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "≈ ${state.remainingMinutes} min",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = leave) { Icon(Icons.Outlined.Close, "Arrêter la séance") }
                    }
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                state.finished -> SessionSummary(state, onFinished, viewModel::more, viewModel::continueToNextBlock)
                state.loaded != null -> CardContent(state.loaded!!, state.index, state.mode, viewModel)
            }
        }
    }

    if (quitting) {
        ModalBottomSheet(onDismissRequest = { quitting = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                Text(
                    "Arrêter la séance ?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                // Vrai à la lettre : chaque carte jugée est déjà enregistrée, les autres restent dues.
                Text(
                    "Rien n'est perdu.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button({ quitting = false }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Reprendre")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        quitting = false
                        // Un bilan sans aucune carte ne dirait rien : on sort directement.
                        if (state.answered > 0) viewModel.stop() else onFinished()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text("Arrêter")
                }
            }
        }
    }
}

@Composable
internal fun CardContent(loaded: LoadedCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    // Une composition par carte : sans clé, deux cartes de même nature se partageaient leur état
    // d'écran, et la suivante s'ouvrait défilée là où l'on avait laissé la précédente.
    key(index) {
        when (loaded) {
            is CharacterCard -> CharacterCardContent(loaded, index, mode, viewModel)
            is RecognitionCard -> RecognitionCardContent(loaded, index, mode, viewModel)
            is RecallCard -> RecallCardContent(loaded, index, mode, viewModel)
            is PairsCard -> PairsCardContent(loaded, index, mode, viewModel)
            is WordCard -> WordCardContent(loaded, index, mode, viewModel)
            is ClozeCard -> ClozeCardContent(loaded, index, mode, viewModel)
            is PinyinCard -> PinyinCardContent(loaded, index, mode, viewModel)
        }
    }
}

/**
 * La fin de séance : ce qui a été fait, ce qui reste à revoir, puis terminer ou prendre cinq
 * minutes de plus.
 *
 * Tant que la journée peut encore être coupée en blocs, un bloc fini n'est pas une journée
 * finie : il le dit, et propose le bloc suivant à la place des cinq minutes. Un « Séance
 * terminée » affiché au tiers du travail se lirait comme une promesse tenue.
 */
@Composable
private fun SessionSummary(
    state: SessionUiState,
    onFinished: () -> Unit,
    onMore: () -> Unit,
    onNextBlock: () -> Unit
) {
    val colors = LocalHanziColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Après un arrêt, pas de bloc suivant à proposer : l'utilisateur vient de dire qu'il
    // s'arrêtait. « Encore 5 min » le ramène quand même là où il en était.
    val block = state.block?.takeIf { it.split && it.hasLater && !state.stopped }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.padding(top = 16.dp).size(80.dp).background(colors.jadeSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Check, null, Modifier.size(40.dp), tint = colors.jade)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            when {
                block != null -> "Bloc ${block.number} sur ${block.count} fait"
                state.answered == 0 && state.mode.isPractice -> "Rien à réviser pour l'instant"
                state.answered == 0 -> "Rien à réviser aujourd'hui"
                state.stopped -> "Séance arrêtée"
                else -> "Séance terminée"
            },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        if (state.answered > 0) {
            // Sous la minute, « 0 min » se lirait comme une séance qui n'a pas eu lieu.
            val time = if (state.secondsSpent < 60) "${state.secondsSpent} s" else "${(state.secondsSpent + 30) / 60} min"
            val cards = if (state.answered > 1) "${state.answered} cartes" else "1 carte"
            Spacer(Modifier.height(4.dp))
            Text("$time · $cards", style = MaterialTheme.typography.bodyMedium, color = muted)

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Les justes se comptent sur les premières réponses : une carte réussie à sa
                // reprise a d'abord été manquée. Sans première réponse, pas de pourcentage.
                Stat(
                    if (state.firstAnswers == 0) "–" else "${state.rightPercent} %",
                    "justes",
                    Modifier.weight(1f)
                )
                Stat(
                    "${state.discovered.size}",
                    if (state.discovered.size > 1) "nouveaux" else "nouveau",
                    Modifier.weight(1f)
                )
                Stat("${state.retries}", if (state.retries > 1) "reprises" else "reprise", Modifier.weight(1f))
            }

            Spacer(Modifier.height(16.dp))
            if (state.missed.isNotEmpty()) {
                Text(
                    "À revoir",
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = muted
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.paper,
                    border = BorderStroke(1.dp, colors.line)
                ) {
                    Column {
                        state.missed.forEachIndexed { i, answer ->
                            if (i > 0) HorizontalDivider(color = colors.line)
                            MissedRow(answer)
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        "Sans faute.",
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = muted
                    )
                }
            }
            if (state.mode.isPractice) {
                Spacer(Modifier.height(12.dp))
                Text("Entraînement : calendrier inchangé", style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }

        if (block != null) {
            Spacer(Modifier.height(12.dp))
            Text("Reste ≈ ${block.laterMinutes} min aujourd'hui.", style = MaterialTheme.typography.bodySmall, color = muted)
        }

        Spacer(Modifier.height(24.dp))
        Button(onFinished, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Terminer")
        }
        // Une révision libre qui n'a rien trouvé ne trouverait rien de plus en cinq minutes.
        if (block != null || state.answered > 0 || !state.mode.isPractice) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = if (block != null) onNextBlock else onMore,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Text(if (block != null) "Bloc suivant" else "Encore 5 min")
            }
        }
    }
}

/** Une case du bilan : un chiffre, et ce qu'il compte. */
@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = LocalHanziColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = colors.paper,
        border = BorderStroke(1.dp, colors.line)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Une ligne « À revoir » : les caractères, puis le pinyin et (le français). */
@Composable
private fun MissedRow(answer: ShownAnswer) {
    val toned = tonedPinyin(answer.pinyin)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(answer.hanzi, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Text(
            buildAnnotatedString {
                append(toned)
                if (answer.french.isNotBlank()) append("  (${answer.french})")
            },
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
