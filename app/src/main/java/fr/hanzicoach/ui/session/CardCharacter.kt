package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.tonedPinyin
import kotlinx.coroutines.delay

@Composable
internal fun CharacterCardContent(loaded: CharacterCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    // Réinitialisé à chaque carte : la clé porte le rang dans la séance, pas seulement
    // l'identité du caractère. Un rattrapage raté deux fois de suite reviendrait autrement avec
    // exactement la même clé, donc avec son tracé déjà complet et son bouton « Continuer ».
    val key = "$index:${loaded.card.itemId}:${loaded.card.skill}:${loaded.card.phase}"
    // Ce qui décide du premier temps, ce n'est pas « c'est une nouveauté » mais « on enseigne
    // avant de demander » : un ré-enseignement remontre lui aussi le modèle avant de le réclamer.
    val teaches = loaded.card.phase.teaches

    var stage by rememberSaveable(key) { mutableStateOf(if (teaches) DiscoveryStage.TRACE else DiscoveryStage.FREE) }
    var progress by rememberSaveable(key) { mutableStateOf(StrokeProgress(0, loaded.detail.strokeCount)) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }

    // Écriture de mémoire : le caractère entier se trace sans être interrompu, puis se vérifie
    // d'un coup. On retient le dernier verdict et le nombre de vérifications ratées — c'est ce
    // dernier, et lui seul, qui mesure la difficulté de la carte.
    val writing = rememberFreeWriteState(key)
    var verdict by rememberSaveable(key) { mutableStateOf<CharacterVerdict?>(null) }
    var failedChecks by rememberSaveable(key) { mutableIntStateOf(0) }
    // Le caractère a été validé à la main, la reconnaissance ayant refusé un tracé juste.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
    val tracing = stage == DiscoveryStage.TRACE
    val answered = !tracing && (verdict is CharacterVerdict.Accepted || revealed || overridden)
    // Le modèle ne revient qu'une fois l'utilisateur visiblement bloqué, et compte alors comme
    // un indice : le montrer plus tôt supprimerait l'effort de rappel, qui est ce qui fait mémoriser.
    val modelGiven = revealed || failedChecks >= MODEL_AFTER_FAILED_CHECKS

    // Le passage du modèle à la mémoire est automatique : dès que le caractère est repassé en
    // entier, le canevas se vide et l'exercice reprend à blanc.
    LaunchedEffect(key, tracing, progress.isComplete) {
        if (tracing && progress.isComplete) {
            delay(TRACE_HANDOVER_MILLIS)
            stage = DiscoveryStage.FREE
            // Le rappel commence ici, pas au chargement de la carte : ce qui précède était du
            // repassage sur modèle, et le compter rendait toute découverte « laborieuse ».
            viewModel.restartClock()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)

        // Le caractère reste affiché pendant qu'on l'apprend, et disparaît dès qu'on le teste :
        // s'il est sous les yeux, l'écrire ne demande plus aucun rappel, et la note déduite de
        // la performance ne voudrait plus rien dire.
        CharacterHeader(loaded, showAnswer = tracing || answered)

        if (tracing) {
            StrokeCanvas(
                strokesJson = loaded.strokesJson,
                mediansJson = loaded.mediansJson,
                mode = GuideMode.TRACE,
                showHint = true,
                onProgress = { progress = it },
                attemptKey = key,
                modifier = Modifier.widthIn(max = 360.dp)
            )
            VerdictMessage(progress.lastVerdict, progress)
            Instruction("Repassez sur le modèle, trait par trait. Le point orange indique où commencer.")
        } else {
            // Le cahier d'écriture ne s'ouvre qu'après une erreur : proposer de repasser sur un
            // caractère écrit du premier coup n'apprendrait rien et allongerait la séance.
            val practising = answered && (revealed || failedChecks > 0)

            // Et quand il s'ouvre, il **remplace** le canevas de l'épreuve. Les deux montrent le
            // même caractère à la même taille au même endroit : empilés, ils faisaient un doublon
            // où celui du haut n'attendait plus rien et où il fallait faire défiler l'écran pour
            // trouver celui sur lequel on peut encore écrire.
            if (!practising) FreeWriteCanvas(
                state = writing,
                strokesJson = loaded.strokesJson,
                showModel = modelGiven || answered,
                enabled = !answered,
                modifier = Modifier.widthIn(max = 360.dp)
            )

            if (answered) {
                AcceptedNote(verdict)
                if (overridden) OverrideNote()
                if (practising) ModelPractice(
                    remember(loaded) {
                        listOf(PracticeGlyph(loaded.detail.glyph, loaded.strokesJson, loaded.mediansJson))
                    }
                )
                Conclusion(
                    loaded = loaded,
                    index = index,
                    viewModel = viewModel,
                    practice = mode.isPractice,
                    failedChecks = failedChecks,
                    hintsUsed = if (modelGiven && !revealed) 1 else 0,
                    revealed = revealed
                )
            } else {
                // Ici, `verdict` non nul ne peut être qu'un refus : une acceptation aurait fait
                // passer la carte en correction. Le rattrapage ne s'offre donc qu'à qui vient
                // d'être refusé, jamais avant d'avoir fait vérifier.
                FreeWriteControls(
                    writing = writing,
                    mediansJson = loaded.mediansJson,
                    verdict = verdict,
                    modelGiven = modelGiven,
                    onVerdict = {
                        verdict = it
                        if (it != null && it !is CharacterVerdict.Accepted) failedChecks++
                    },
                    onOverride = {
                        // Toutes les vérifications tombent, et pas seulement celle qu'on
                        // conteste : ce que le rattrapage constate, c'est que le caractère était
                        // su, et un caractère su ne se note pas « à revoir » parce que la
                        // reconnaissance a buté dessus. Le compte remis à zéro retire du même
                        // coup l'indice du modèle — il n'est offert qu'au bout de deux échecs,
                        // il n'en reste aucun.
                        failedChecks = 0
                        overridden = true
                    }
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

/**
 * L'en-tête d'une carte de caractère : le glyphe, sa lecture, ses sens.
 *
 * Ce que la réponse contient est caché mais **garde sa place**, au lieu de disparaître de la
 * mise en page. Sans cela, le passage du repassage à l'écriture de mémoire faisait remonter le
 * carré d'écriture d'une centaine de points juste avant qu'on y pose le doigt — et il
 * redescendait d'autant à la correction.
 */
@Composable
private fun CharacterHeader(loaded: CharacterCard, showAnswer: Boolean) {
    // `clearAndSetSemantics` avec le glyphe : invisible ne suffit pas, un lecteur d'écran
    // lirait la réponse pendant qu'on cherche.
    val hiddenAnswer = Modifier
        .alpha(if (showAnswer) 1f else 0f)
        .clearAndSetSemantics {}

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            hiddenAnswer,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(loaded.detail.glyph, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(tonedPinyin(loaded.detail.pinyin), style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            Meanings.summary(loaded.detail.meanings),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        // Le radical et la décomposition ne paraissent qu'à la correction : ils nomment les
        // composants du caractère, donc les afficher pendant l'épreuve reviendrait à en souffler
        // le tracé. Sous les yeux de l'utilisateur pendant qu'il cherche, il ne reste que le sens.
        loaded.detail.decomposition?.let {
            Text("Décomposition : $it  ·  Radical : ${loaded.detail.radical ?: "—"}",
                modifier = hiddenAnswer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
