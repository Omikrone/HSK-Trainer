package fr.hanzicoach.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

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
     * La clé, elle, ne porte que le mode : les deux natures de séance ne partagent pas leur
     * état, mais chacune garde un seul ViewModel quel que soit le nombre de lancements.
     */
    runId: Int = 0,
    viewModel: SessionViewModel = viewModel(
        key = mode.name,
        factory = SessionViewModel.factory(mode)
    )
) {
    LaunchedEffect(viewModel, runId) { viewModel.start(runId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Le retour du téléphone quitte la séance comme la croix, au lieu de quitter l'application.
    BackHandler(onBack = onFinished)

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
                state.finished -> SessionSummary(state, onFinished, viewModel::continueToNextBlock)
                state.loaded != null -> CardContent(state.loaded!!, state.index, state.mode, viewModel)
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
            is WordCard -> WordCardContent(loaded, index, mode, viewModel)
            is ClozeCard -> ClozeCardContent(loaded, index, mode, viewModel)
            is PinyinCard -> PinyinCardContent(loaded, index, mode, viewModel)
        }
    }
}

/**
 * La fin de séance, dans ses deux sens.
 *
 * Une journée coupée en blocs en connaît deux : le bloc est fini, mais la journée ne l'est pas.
 * Les confondre était le seul vrai risque du découpage — un « Séance terminée » affiché au tiers
 * du travail se lit comme une promesse tenue, et le reste de la journée ne serait jamais réclamé.
 * D'où un écran qui dit où l'on en est, ce qui attend encore, et qui laisse le choix entre
 * enchaîner et revenir plus tard : le découpage pose des points d'arrêt, il n'impose pas de pause.
 */
@Composable
private fun SessionSummary(
    state: SessionUiState,
    onFinished: () -> Unit,
    onNextBlock: () -> Unit
) = Column(
    Modifier.fillMaxSize().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
) {
    val block = state.block?.takeIf { it.split && it.hasLater }
    Icon(
        if (block != null) Icons.Outlined.HourglassBottom else Icons.Outlined.Celebration,
        null,
        Modifier.size(56.dp),
        tint = MaterialTheme.colorScheme.primary
    )
    Spacer(Modifier.height(12.dp))
    Text(
        when {
            block != null -> "Bloc ${block.number} sur ${block.count} terminé"
            state.answered > 0 && state.mode.isPractice -> "Révision libre terminée"
            state.answered > 0 -> "Séance terminée"
            state.mode.isPractice -> "Rien à réviser pour l'instant"
            else -> "Rien à réviser aujourd'hui"
        },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    if (state.answered > 0) {
        Spacer(Modifier.height(8.dp))
        Text(
            "${state.correct} sur ${state.answered} retrouvés · " +
                // Sous la minute, « 0 min » se lisait comme une séance qui n'a pas eu lieu.
                if (state.secondsSpent < 60) "${state.secondsSpent} s" else "${(state.secondsSpent + 30) / 60} min"
        )
        if (state.mode.isPractice) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Entraînement libre : rien de tout cela n'a modifié votre progression.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
    if (block != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Il reste ~${block.laterMinutes} min aujourd'hui, à faire quand vous voulez : la " +
                "séance vous attendra là où elle s'arrête.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        // S'arrêter est l'action principale, et enchaîner la seconde : quelqu'un qui a demandé
        // une séance en trois fois a dit qu'il n'avait pas la journée devant lui. Le bouton
        // d'en dessous reste là pour les jours où il l'a quand même.
        Button(onFinished, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Text("Revenir plus tard")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onNextBlock, Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
            Text("Enchaîner le bloc ${block.number + 1}")
        }
    } else {
        Spacer(Modifier.height(24.dp))
        Button(onFinished) { Text("Retour") }
    }
}
