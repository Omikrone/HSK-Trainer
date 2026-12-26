package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.SpeakButton
import fr.hanzicoach.ui.tonedPinyin

/**
 * Une carte d'écriture de caractère (maquette : « Repasser » puis « Écrire »).
 *
 * En découverte, on ne fait que repasser sur le modèle : la réussite reste affichée avec les mots
 * courants du caractère jusqu'à « Continuer », sans note ni écriture de mémoire — le « Retrouver »
 * qui suit de quelques cartes pose la première question. En ré-enseignement, on repasse d'abord
 * sur le modèle, puis, après « Continuer », on écrit le caractère de mémoire. Sinon, on l'écrit de
 * mémoire tout de suite, avec « Indice » (modèle en filigrane) et « Je ne sais pas » pour sortir.
 *
 * En reprise (la même carte, ratée un peu plus tôt dans la séance), on ne fait que repasser sur
 * le modèle : c'est la forme simple de la maquette. La correction s'affiche sous le tracé réussi,
 * toujours encadré, et n'avance qu'avec son propre « Continuer ».
 */
@Composable
internal fun CharacterCardContent(loaded: CharacterCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    // Réinitialisé à chaque carte : la clé porte le rang dans la séance, pas seulement
    // l'identité du caractère. Un rattrapage raté deux fois de suite reviendrait autrement avec
    // exactement la même clé, donc avec son tracé déjà complet et son bouton « Continuer ».
    val key = "$index:${loaded.card.itemId}:${loaded.card.skill}:${loaded.card.phase}"
    // Ce qui décide du premier temps, ce n'est pas « c'est une nouveauté » mais « on enseigne
    // avant de demander » : un ré-enseignement remontre lui aussi le modèle avant de le réclamer.
    val teaches = loaded.card.phase.teaches
    // Une reprise se contente du repassage : la réécriture de mémoire vient demain.
    val traceOnly = loaded.card.phase == Phase.RECOVERY

    var stage by rememberSaveable(key) {
        mutableStateOf(if (teaches || traceOnly) DiscoveryStage.TRACE else DiscoveryStage.FREE)
    }
    // Au moins un trait attendu tant que le canevas n'a pas donné le vrai compte : un total nul
    // passerait pour un tracé déjà réussi.
    var progress by rememberSaveable(key) { mutableStateOf(StrokeProgress(0, maxOf(1, loaded.detail.strokeCount))) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    // « Indice » : le modèle en filigrane et le nombre de traits, demandés avant d'être bloqué.
    var hinted by rememberSaveable(key) { mutableStateOf(false) }

    // Écriture de mémoire : le caractère entier se trace sans être interrompu, puis se vérifie
    // d'un coup. On retient le dernier verdict et le nombre de vérifications ratées — c'est ce
    // dernier, avec l'aide prise, qui mesure la difficulté de la carte.
    val writing = rememberFreeWriteState(key)
    var verdict by rememberSaveable(key) { mutableStateOf<CharacterVerdict?>(null) }
    var failedChecks by rememberSaveable(key) { mutableIntStateOf(0) }
    // Le caractère a été validé à la main, la reconnaissance ayant refusé un tracé juste.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
    val tracing = stage == DiscoveryStage.TRACE
    val answered = !tracing && (verdict is CharacterVerdict.Accepted || revealed || overridden)
    // Le modèle ne vient que sur demande (« Indice ») ou une fois l'utilisateur visiblement
    // bloqué, et compte alors comme une aide : le montrer d'office supprimerait l'effort de
    // rappel, qui est ce qui fait mémoriser.
    val modelGiven = revealed || hinted || failedChecks >= MODEL_AFTER_FAILED_CHECKS

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)

        // Pendant l'épreuve, le caractère n'est jamais affiché : s'il est sous les yeux, l'écrire
        // ne demande plus aucun rappel, et la note déduite de la performance ne voudrait plus
        // rien dire. On donne le sens et la lecture ; la correction redonne tout.
        val meaning = Meanings.first(loaded.detail.meanings)
        CardTitle(
            when {
                tracing -> "Repasse"
                meaning.isBlank() -> "Écris"
                else -> "Écris « $meaning »"
            }
        )
        val reading = tonedPinyin(loaded.detail.pinyin)
        val strokes = loaded.detail.strokeCount
        val subtitle = buildAnnotatedString {
            append(reading)
            // En repassage, le caractère est sous les yeux (le modèle) : sa traduction suit.
            if (tracing) {
                val gloss = Meanings.summary(loaded.detail.meanings)
                if (gloss.isNotBlank()) append(if (reading.isEmpty()) "($gloss)" else " ($gloss)")
            }
            if (hinted && !answered) append(" · $strokes trait${if (strokes > 1) "s" else ""}")
        }
        if (subtitle.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // En repassage, le caractère est sous les yeux : l'entendre ne donne rien.
                if (tracing) SpeakButton(loaded.detail.glyph)
            }
        }

        if (tracing) {
            val won = progress.isComplete
            TracePad(
                strokesJson = loaded.strokesJson,
                mediansJson = loaded.mediansJson,
                attemptKey = key,
                won = won,
                onProgress = { progress = it }
            )
            if (won && traceOnly) {
                // Reprise : le modèle repassé jusqu'au bout compte comme réussi. Les hésitations
                // du tracé guidé ne pèsent pas sur la note, comme en découverte.
                Conclusion(
                    loaded = loaded,
                    index = index,
                    viewModel = viewModel,
                    practice = mode.isPractice,
                    failedChecks = 0,
                    hintsUsed = 0,
                    revealed = false
                )
            } else if (won && loaded.card.phase == Phase.DISCOVERY) {
                // Découverte : repasser suffit. Ni écriture de mémoire ni note ce jour-là — c'est
                // le « Retrouver » de quelques cartes plus loin qui pose la première question. La
                // carte est tout de même close dès la réussite (le caractère est vu), et ses mots
                // courants viennent avec : la découverte, c'est le caractère, son sens, ses mots.
                LaunchedEffect(index, loaded) { viewModel.judge(Rating.GOOD, failedChecks = 0, hintsUsed = 0) }
                ExampleWords(loaded.examples)
                TraceWon(onContinue = viewModel::next)
            } else if (won) {
                // Ré-enseignement : la réussite reste à l'écran jusqu'à ce bouton, rien ne passe
                // tout seul, puis le caractère se réécrit de mémoire.
                TraceWon {
                    stage = DiscoveryStage.FREE
                    // Le rappel commence ici, pas au chargement de la carte : ce qui précède était du
                    // repassage sur modèle, et le compter rendait toute découverte « laborieuse ».
                    viewModel.restartClock()
                }
            } else {
                VerdictMessage(progress.lastVerdict, progress)
            }
        } else {
            // Le cahier d'écriture ne s'ouvre qu'après une erreur : proposer de repasser sur un
            // caractère écrit du premier coup n'apprendrait rien et allongerait la séance.
            val practising = answered && (revealed || failedChecks > 0)

            // Et quand il s'ouvre, il **remplace** le canevas de l'épreuve. Les deux montrent le
            // même caractère à la même taille au même endroit : empilés, ils faisaient un doublon
            // où celui du haut n'attendait plus rien et où il fallait faire défiler l'écran pour
            // trouver celui sur lequel on peut encore écrire.
            // Juste du premier coup (ou déclaré juste) : le cadre vert le dit jusqu'à « Continuer ».
            if (!practising) WonFrame(
                won = answered && !revealed && (verdict is CharacterVerdict.Accepted || overridden),
                description = "Juste"
            ) {
                FreeWriteCanvas(
                    state = writing,
                    strokesJson = loaded.strokesJson,
                    showModel = modelGiven || answered,
                    enabled = !answered
                )
            }

            if (answered) {
                AcceptedNote(verdict)
                if (overridden) OverrideNote()
                if (practising) ModelPractice(
                    remember(loaded) {
                        listOf(PracticeGlyph(loaded.detail.glyph, loaded.strokesJson, loaded.mediansJson))
                    }
                )
                ExampleWords(loaded.examples)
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
                        // coup le modèle offert au bout de deux échecs ; un « Indice » demandé,
                        // lui, reste compté.
                        failedChecks = 0
                        overridden = true
                    },
                    onHint = { hinted = true }
                )
                TextButton({ revealed = true }) { Text("Je ne sais pas") }
            }
        }
    }
}

/**
 * Les mots courants qui contiennent le caractère, chacun déjà suivi de sa traduction. Ils
 * viennent avec la correction, pas pendant le tracé : à ce moment-là, l'écran ne montre que ce
 * qu'il faut faire.
 */
@Composable
private fun ExampleWords(examples: List<String>) {
    if (examples.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Mots",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        examples.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
