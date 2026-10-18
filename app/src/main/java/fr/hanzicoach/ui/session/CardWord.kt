package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * Une carte de vocabulaire : le sens français est posé, le mot se trace case par case.
 *
 * Une fois le mot connu, il n'est **jamais** affiché avant d'être retrouvé — ni en chinois, ni en
 * pinyin : il n'y a alors rien à apprendre à tracer, seulement une association sens → forme.
 *
 * Sa découverte, elle, se joue en deux temps comme celle d'un caractère : le mot est d'abord
 * montré et repassé case par case, puis écrit de mémoire. Ce temps-là manquait, et la carte
 * demandait d'écrire un mot que rien n'avait jamais enseigné. Savoir écrire 一, 点 et 儿 ne dit pas
 * que « un peu » s'écrit 一点儿 : c'est précisément ce que la carte a à apprendre, et le déblocage
 * par les caractères ne fait que garantir qu'aucune case ne sera un caractère neuf.
 *
 * Les cases s'enchainent : chaque caractère se valide séparément, avec le même canevas et le
 * même validateur que l'écriture d'un caractère isolé, et la case suivante ne s'ouvre qu'une
 * fois la précédente acceptée. Les échecs de toutes les cases s'additionnent en un seul compteur,
 * qui est ce que la note déduite regarde — se tromper deux fois sur la première case et une fois
 * sur la seconde doit peser comme trois échecs sur un caractère. Le **modèle**, lui, ne se partage
 * pas : il revient dans la case où l'on bute, et dans elle seule. Compté globalement, deux échecs
 * sur la première case offraient le modèle de toutes les suivantes, qu'on n'avait pas même
 * essayées.
 */
@Composable
internal fun WordCardContent(loaded: WordCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var stage by rememberSaveable(key) {
        mutableStateOf(if (loaded.card.phase.teaches) DiscoveryStage.TRACE else DiscoveryStage.FREE)
    }
    var boxIndex by rememberSaveable(key) { mutableIntStateOf(0) }
    var failedChecks by rememberSaveable(key) { mutableIntStateOf(0) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    var progress by rememberSaveable(key) { mutableStateOf(StrokeProgress(0, 0)) }
    // Les cases où l'on s'est trompé : ce sont elles, et pas le mot entier, qu'on aura à repasser.
    val missed = rememberSaveable(key, saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        mutableStateListOf<Int>()
    }

    val tracing = stage == DiscoveryStage.TRACE
    val answered = !tracing && (boxIndex >= loaded.boxes.size || revealed)

    // Le repassage passe d'une case à l'autre tout seul, puis rend la main à l'écriture de
    // mémoire, qui reprend le mot depuis la première case. Le total nul marque une remise à zéro
    // et ne déclenche rien : sans cette borne, l'effet relancé par la case suivante lirait encore
    // le caractère complet de la précédente et sauterait une case.
    LaunchedEffect(key, tracing, boxIndex, progress) {
        if (!tracing || progress.total == 0 || !progress.isComplete) return@LaunchedEffect
        delay(TRACE_HANDOVER_MILLIS)
        progress = StrokeProgress(0, 0)
        if (boxIndex + 1 < loaded.boxes.size) {
            boxIndex++
        } else {
            boxIndex = 0
            stage = DiscoveryStage.FREE
            // Le rappel commence ici : ce qui précède était de la découverte, et la compter
            // ferait passer tout mot neuf pour laborieusement retrouvé.
            viewModel.restartClock()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        WordPrompt(loaded, showAnswer = tracing || answered, discovering = tracing)

        // Le rang n'est dit que s'il y a un rang à tenir : « Caractère 1 sur 1 » sur un mot
        // d'un seul caractère n'annonce rien.
        if (!answered && loaded.boxes.size > 1) Text(
            "Caractère ${boxIndex + 1} sur ${loaded.boxes.size}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (tracing) {
            val box = loaded.boxes[boxIndex]
            StrokeCanvas(
                strokesJson = box.strokesJson,
                mediansJson = box.mediansJson,
                mode = GuideMode.TRACE,
                showHint = true,
                onProgress = { progress = it },
                // La clé porte le rang de la case : sans elle, la case suivante rouvrirait le
                // canevas déjà rempli par la précédente.
                attemptKey = "$key@$boxIndex",
                modifier = Modifier.widthIn(max = 360.dp)
            )
            VerdictMessage(progress.lastVerdict, progress)
            Instruction(
                "Repassez sur chaque caractère du mot ; vous l'écrirez ensuite de mémoire."
            )
        } else if (answered) {
            // Après un mot manqué, on repasse les cases qui ont résisté. Un mot révélé les
            // compte toutes à partir de celle où l'on a renoncé : les précédentes étaient justes.
            val practice = remember(loaded, revealed, boxIndex) {
                val indices = (missed + if (revealed) (boxIndex until loaded.boxes.size) else emptyList())
                    .distinct()
                    .sorted()
                indices.map {
                    val box = loaded.boxes[it]
                    PracticeGlyph(box.detail.glyph, box.strokesJson, box.mediansJson)
                }
            }
            ModelPractice(practice)
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = failedChecks,
                hintsUsed = if (revealed) 1 else 0,
                revealed = revealed
            )
        } else {
            WordBoxWriter(
                key = "${key}#${boxIndex}",
                box = loaded.boxes[boxIndex],
                onAccepted = { boxIndex++ },
                onFailed = {
                    failedChecks++
                    if (boxIndex !in missed) missed += boxIndex
                },
                onOverridden = { refused ->
                    // Toute la case est blanchie, pas seulement sa dernière vérification : ce
                    // qu'on conteste, c'est que la reconnaissance ait refusé un caractère su.
                    // Les autres cases gardent les leurs — le rattrapage ne parle que de celle-ci.
                    failedChecks = (failedChecks - refused).coerceAtLeast(0)
                    missed.remove(boxIndex)
                    boxIndex++
                }
            )
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}

/**
 * Le sens français, seul point de départ ; le mot lui-même n'arrive qu'à la correction — ou
 * d'emblée, quand la carte est là pour le faire découvrir.
 */
@Composable
private fun WordPrompt(loaded: WordCard, showAnswer: Boolean, discovering: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            Meanings.summary(loaded.meanings),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        if (showAnswer) {
            Text(loaded.hanzi, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            Text(tonedPinyin(loaded.pinyin), style = MaterialTheme.typography.titleMedium)
            if (discovering) Instruction("Voici comment ce sens s'écrit en chinois.")
        } else {
            Instruction("Écrivez ce mot en chinois, un caractère par case.")
        }
    }
}

/**
 * Une case : le même canevas et le même validateur qu'un caractère isolé.
 *
 * Ses échecs sont comptés ici autant que remontés à la carte : c'est cette case-là, et pas le mot
 * entier, qui décide de rendre son modèle. Ils sont remontés malgré tout, parce que la note de la
 * carte, elle, se juge sur le mot entier.
 */
@Composable
private fun WordBoxWriter(
    key: String,
    box: WordBox,
    onAccepted: () -> Unit,
    onFailed: () -> Unit,
    /**
     * La case est déclarée juste à la main : elle s'ouvre sur la suivante sans laisser d'échec
     * derrière elle. Le nombre de vérifications qu'elle a essuyées est porté par l'appel, car
     * c'est la carte qui tient le compte du mot entier : la case sait combien elle en a refusé,
     * elle seule peut dire combien il y a à rendre.
     */
    onOverridden: (Int) -> Unit
) {
    val writing = rememberFreeWriteState(key)
    var verdict by rememberSaveable(key) { mutableStateOf<CharacterVerdict?>(null) }
    var failures by rememberSaveable(key) { mutableIntStateOf(0) }
    val modelGiven = failures >= MODEL_AFTER_FAILED_CHECKS

    FreeWriteCanvas(
        state = writing,
        strokesJson = box.strokesJson,
        showModel = modelGiven,
        enabled = true,
        modifier = Modifier.widthIn(max = 360.dp)
    )
    // Une case acceptée passe à la suivante et ce canevas disparaît : `verdict` non nul ne peut
    // donc être ici qu'un refus, celui-là même que le rattrapage conteste.
    FreeWriteControls(
        writing = writing,
        mediansJson = box.mediansJson,
        verdict = verdict,
        modelGiven = modelGiven,
        onVerdict = {
            verdict = it
            when {
                it == null -> Unit
                it is CharacterVerdict.Accepted -> onAccepted()
                else -> { failures++; onFailed() }
            }
        },
        onOverride = { onOverridden(failures) }
    )
}
