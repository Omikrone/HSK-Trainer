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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.SpeakButton
import fr.hanzicoach.ui.tonedPinyin

/**
 * Une carte de vocabulaire : le sens français est posé, le mot s'écrit case par case.
 *
 * Une fois le mot connu, il n'est **jamais** affiché en chinois avant d'être retrouvé : on donne
 * le sens et la lecture (maquette, écran « Écrire »), la correction redonne tout.
 *
 * Sa découverte, elle, le montre : le mot est repassé case par case, sans note ni écriture de
 * mémoire ce jour-là — le « Retrouver » qui suit de quelques cartes pose la première question.
 * Un ré-enseignement se joue en deux temps : repasser case par case, puis écrire de mémoire.
 * Savoir écrire 一, 点 et 儿 ne dit pas que « un peu » s'écrit 一点儿 : c'est précisément ce que
 * la carte a à apprendre, et le déblocage par les caractères ne fait que garantir qu'aucune case
 * ne sera un caractère neuf.
 *
 * Rien ne passe tout seul : une case repassée ou écrite juste reste affichée en vert, avec sa
 * coche, jusqu'à « Continuer ». La case suivante ne s'ouvre qu'à ce moment-là.
 *
 * En reprise (le même mot, raté un peu plus tôt dans la séance), on ne fait que repasser le mot
 * case par case : c'est la forme simple de la maquette. La correction s'affiche sous la dernière
 * case repassée et n'avance qu'avec son propre « Continuer ».
 *
 * Chaque case se valide séparément, avec le même canevas et le même validateur que l'écriture
 * d'un caractère isolé. Les échecs de toutes les cases s'additionnent en un seul compteur, qui
 * est ce que la note déduite regarde — se tromper deux fois sur la première case et une fois sur
 * la seconde doit peser comme trois échecs sur un caractère. Le **modèle**, lui, ne se partage
 * pas : il revient dans la case où l'on bute (ou dont on a demandé l'indice), et dans elle seule.
 */
@Composable
internal fun WordCardContent(loaded: WordCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    val size = loaded.boxes.size
    // Le départ d'un repassage : le vrai total arrive du canevas, mais un total nul marquerait
    // la case comme déjà faite le temps de cette première mesure.
    fun traceStart(box: Int) = StrokeProgress(0, maxOf(1, loaded.boxes.getOrNull(box)?.detail?.strokeCount ?: 0))

    // Une reprise se contente du repassage : la réécriture de mémoire vient demain.
    val traceOnly = loaded.card.phase == Phase.RECOVERY
    var stage by rememberSaveable(key) {
        mutableStateOf(if (loaded.card.phase.teaches || traceOnly) DiscoveryStage.TRACE else DiscoveryStage.FREE)
    }
    var boxIndex by rememberSaveable(key) { mutableIntStateOf(0) }
    var failedChecks by rememberSaveable(key) { mutableIntStateOf(0) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    var progress by rememberSaveable(key) { mutableStateOf(traceStart(0)) }
    // La case en cours vient d'être écrite juste : elle reste à l'écran jusqu'à « Continuer ».
    var boxWon by rememberSaveable(key) { mutableStateOf(false) }
    // Les cases où l'on s'est trompé : ce sont elles, et pas le mot entier, qu'on aura à repasser.
    val missed = rememberSaveable(key, saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        mutableStateListOf<Int>()
    }
    // Les cases dont on a demandé l'indice : chacune compte comme une aide.
    val hinted = rememberSaveable(key, saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) {
        mutableStateListOf<Int>()
    }

    val tracing = stage == DiscoveryStage.TRACE
    val answered = !tracing && (boxIndex >= size || revealed)
    val colors = LocalHanziColors.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)

        val meaning = Meanings.first(loaded.meanings)
        CardTitle(
            when {
                tracing -> "Repasse"
                meaning.isBlank() -> "Écris"
                else -> "Écris « $meaning »"
            }
        )
        val reading = tonedPinyin(loaded.pinyin)
        val subtitle = buildAnnotatedString {
            if (tracing) {
                // En repassage, le mot est sous les yeux : on le montre entier, la case en cours
                // en vert, suivi de sa lecture et de sa traduction.
                if (size > 1) {
                    loaded.boxes.forEachIndexed { i, box ->
                        if (i == boxIndex) {
                            withStyle(SpanStyle(color = colors.jade, fontWeight = FontWeight.ExtraBold)) {
                                append(box.detail.glyph)
                            }
                        } else {
                            append(box.detail.glyph)
                        }
                    }
                    if (reading.isNotEmpty()) append(" ")
                }
                append(reading)
                val gloss = Meanings.summary(loaded.meanings)
                if (gloss.isNotBlank()) append(if (length == 0) "($gloss)" else " ($gloss)")
            } else {
                append(reading)
                if (!answered && boxIndex < size && boxIndex in hinted) {
                    val strokes = loaded.boxes[boxIndex].detail.strokeCount
                    append(" · $strokes trait${if (strokes > 1) "s" else ""}")
                }
            }
        }
        if (subtitle.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // En repassage, le mot est sous les yeux : l'entendre ne donne rien.
                if (tracing) SpeakButton(loaded.hanzi)
            }
        }

        // Le rang n'est dit que pendant l'écriture de mémoire d'un mot de plusieurs caractères :
        // en repassage, le mot affiché le montre déjà.
        if (!tracing && !answered && size > 1) Text(
            "Caractère ${boxIndex + 1} / $size",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (tracing) {
            val box = loaded.boxes[boxIndex]
            val won = progress.isComplete
            TracePad(
                strokesJson = box.strokesJson,
                mediansJson = box.mediansJson,
                // La clé porte le rang de la case : sans elle, la case suivante rouvrirait le
                // canevas déjà rempli par la précédente (妈妈 a deux fois le même caractère).
                attemptKey = "$key@$boxIndex",
                won = won,
                onProgress = { progress = it }
            )
            if (won && traceOnly && boxIndex + 1 >= size) {
                // Reprise : le mot repassé jusqu'au bout compte comme réussi. Les hésitations du
                // tracé guidé ne pèsent pas sur la note, comme en découverte.
                Conclusion(
                    loaded = loaded,
                    index = index,
                    viewModel = viewModel,
                    practice = mode.isPractice,
                    failedChecks = 0,
                    hintsUsed = 0,
                    revealed = false
                )
            } else if (won && loaded.card.phase == Phase.DISCOVERY && boxIndex + 1 >= size) {
                // Découverte : le mot repassé jusqu'au bout suffit. Ni écriture de mémoire ni note
                // ce jour-là — le « Retrouver » de quelques cartes plus loin pose la première
                // question —, mais la carte est close dès la dernière case réussie.
                LaunchedEffect(index, loaded) { viewModel.judge(Rating.GOOD, failedChecks = 0, hintsUsed = 0) }
                TraceWon(onContinue = viewModel::next)
            } else if (won) {
                TraceWon {
                    if (boxIndex + 1 < size) {
                        progress = traceStart(boxIndex + 1)
                        boxIndex++
                    } else {
                        progress = traceStart(0)
                        boxIndex = 0
                        stage = DiscoveryStage.FREE
                        // Le rappel commence ici : ce qui précède était de la découverte, et la
                        // compter ferait passer tout mot neuf pour laborieusement retrouvé.
                        viewModel.restartClock()
                    }
                }
            } else {
                VerdictMessage(progress.lastVerdict, progress)
            }
        } else if (answered) {
            // Après un mot manqué, on repasse les cases qui ont résisté. Un mot révélé les
            // compte toutes à partir de celle où l'on a renoncé : les précédentes étaient justes.
            val practice = remember(loaded, revealed, boxIndex) {
                val indices = (missed + if (revealed) (boxIndex until size) else emptyList())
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
                hintsUsed = hinted.size + (if (revealed) 1 else 0),
                revealed = revealed
            )
        } else {
            WordBoxWriter(
                key = "${key}#${boxIndex}",
                box = loaded.boxes[boxIndex],
                won = boxWon,
                hinted = boxIndex in hinted,
                onHint = { if (boxIndex !in hinted) hinted += boxIndex },
                // La dernière case juste mène droit à la correction, qui a son propre
                // « Continuer » ; les autres restent affichées jusqu'au leur.
                onAccepted = { if (boxIndex + 1 < size) boxWon = true else boxIndex++ },
                onContinue = {
                    boxWon = false
                    boxIndex++
                },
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
            if (!boxWon) TextButton({ revealed = true }) { Text("Je ne sais pas") }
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
    /** La case vient d'être acceptée : elle reste affichée, en vert, jusqu'à [onContinue]. */
    won: Boolean,
    hinted: Boolean,
    onHint: () -> Unit,
    onAccepted: () -> Unit,
    onContinue: () -> Unit,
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
    val modelGiven = hinted || failures >= MODEL_AFTER_FAILED_CHECKS

    WonFrame(won = won, description = "Case juste") {
        FreeWriteCanvas(
            state = writing,
            strokesJson = box.strokesJson,
            showModel = modelGiven || won,
            enabled = !won
        )
    }
    if (won) {
        AcceptedNote(verdict)
        TraceWon(label = "✓ Juste", onContinue = onContinue)
    } else {
        // Une case acceptée reste affichée sans ces commandes : `verdict` non nul ne peut donc
        // être ici qu'un refus, celui-là même que le rattrapage conteste.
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
            onOverride = { onOverridden(failures) },
            onHint = onHint
        )
    }
}
