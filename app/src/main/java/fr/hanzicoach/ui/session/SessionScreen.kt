package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.AnswerNormalizer
import fr.hanzicoach.domain.CharacterValidator
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.PinyinCheck
import fr.hanzicoach.domain.PinyinFormatter
import fr.hanzicoach.domain.PinyinVerdict
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.StrokeVerdict
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.toneColor
import fr.hanzicoach.ui.tonedPinyin
import kotlinx.coroutines.delay

/**
 * Les deux temps d'une carte de découverte, enchaînés sans intervention : on repasse sur le
 * modèle, puis on écrit de mémoire. Un mot neuf suit le même chemin qu'un caractère neuf, case
 * après case.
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
private fun CardContent(loaded: LoadedCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    when (loaded) {
        is CharacterCard -> CharacterCardContent(loaded, index, mode, viewModel)
        is RecognitionCard -> RecognitionCardContent(loaded, index, mode, viewModel)
        is WordCard -> WordCardContent(loaded, index, mode, viewModel)
        is ClozeCard -> ClozeCardContent(loaded, index, mode, viewModel)
        is PinyinCard -> PinyinCardContent(loaded, index, mode, viewModel)
    }
}

/**
 * Une carte de reconnaissance : le caractère est montré, son sens est à désigner parmi quatre.
 *
 * C'est la carte la plus courte de la séance, et c'est voulu. Elle sert surtout à vérifier les
 * déclarations du triage, qui se comptent par centaines : les faire toutes écrire de mémoire
 * revenait à demander des heures pour confirmer ce qui était déjà su — c'est précisément ce qui
 * faisait déborder la première séance, la carte étant facturée six secondes et en coûtant trente.
 *
 * Une proposition écartée reste affichée, barrée : savoir ce qu'on vient d'éliminer fait partie
 * de ce qu'on apprend, et la masquer donnerait en prime une réponse par soustraction.
 */
@Composable
private fun RecognitionCardContent(loaded: RecognitionCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var rejected by remember(key) { mutableStateOf(emptySet<String>()) }
    var solved by remember(key) { mutableStateOf(false) }
    var revealed by remember(key) { mutableStateOf(false) }
    // Une carte qui enseigne se joue en deux temps, comme la découverte d'un tracé : on montre
    // d'abord, on demande ensuite. Sans ce premier temps, découvrir un caractère par la
    // reconnaissance revenait à le faire deviner — la carte n'avait jamais rien montré.
    var teaching by remember(key) { mutableStateOf(loaded.card.phase.teaches) }
    val answered = solved || revealed

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        AssistChip({}, { Text("Reconnaissance") })
        Text(loaded.glyph, fontSize = 96.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

        if (teaching) {
            Text(tonedPinyin(loaded.pinyin), style = MaterialTheme.typography.headlineSmall)
            Text(
                Meanings.all(loaded.meanings),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            // Les mots qui l'emploient donnent le contexte que la glose seule ne donne pas : 什 ne
            // veut rien dire tout seul, 什么 se retient d'un coup.
            loaded.examples.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Instruction(
                if (loaded.card.itemType == ItemType.WORD) "Retenez ce mot et son sens."
                else "Retenez ce caractère et son sens. On ne vous demandera pas de l'écrire."
            )
            Button(
                onClick = { teaching = false; viewModel.restartClock() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) { Text("J'ai retenu") }
        } else if (answered) {
            // La lecture accompagne le sens dès que la réponse est donnée : la carte ne
            // l'interroge pas, mais quitter un caractère sans savoir comment il se dit laissait
            // la moitié de ce qu'on vient d'apprendre à la porte.
            Text(tonedPinyin(loaded.pinyin), style = MaterialTheme.typography.headlineSmall)
            Text(
                loaded.answer,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = if (solved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = rejected.size,
                hintsUsed = 0,
                revealed = revealed
            )
        } else {
            Instruction(
                if (loaded.card.itemType == ItemType.WORD) "Que veut dire ce mot ?"
                else "Que veut dire ce caractère ?"
            )
            loaded.options.forEach { option ->
                val wrong = option in rejected
                OutlinedButton(
                    onClick = { if (option == loaded.answer) solved = true else rejected = rejected + option },
                    enabled = !wrong,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                ) {
                    Text(
                        option,
                        textAlign = TextAlign.Center,
                        textDecoration = if (wrong) TextDecoration.LineThrough else null
                    )
                }
            }
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}

@Composable
private fun CharacterCardContent(loaded: CharacterCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    // Réinitialisé à chaque carte : la clé porte le rang dans la séance, pas seulement
    // l'identité du caractère. Un rattrapage raté deux fois de suite reviendrait autrement avec
    // exactement la même clé, donc avec son tracé déjà complet et son bouton « Continuer ».
    val key = "$index:${loaded.card.itemId}:${loaded.card.skill}:${loaded.card.phase}"
    // Ce qui décide du premier temps, ce n'est pas « c'est une nouveauté » mais « on enseigne
    // avant de demander » : un ré-enseignement remontre lui aussi le modèle avant de le réclamer.
    val teaches = loaded.card.phase.teaches

    var stage by remember(key) { mutableStateOf(if (teaches) DiscoveryStage.TRACE else DiscoveryStage.FREE) }
    var progress by remember(key) { mutableStateOf(StrokeProgress(0, loaded.detail.strokeCount)) }
    var revealed by remember(key) { mutableStateOf(false) }

    // Écriture de mémoire : le caractère entier se trace sans être interrompu, puis se vérifie
    // d'un coup. On retient le dernier verdict et le nombre de vérifications ratées — c'est ce
    // dernier, et lui seul, qui mesure la difficulté de la carte.
    val writing = rememberFreeWriteState(key)
    var verdict by remember(key) { mutableStateOf<CharacterVerdict?>(null) }
    var failedChecks by remember(key) { mutableIntStateOf(0) }
    // Le caractère a été validé à la main, la reconnaissance ayant refusé un tracé juste.
    var overridden by remember(key) { mutableStateOf(false) }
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
private fun WordCardContent(loaded: WordCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var stage by remember(key) {
        mutableStateOf(if (loaded.card.phase.teaches) DiscoveryStage.TRACE else DiscoveryStage.FREE)
    }
    var boxIndex by remember(key) { mutableIntStateOf(0) }
    var failedChecks by remember(key) { mutableIntStateOf(0) }
    var revealed by remember(key) { mutableStateOf(false) }
    var progress by remember(key) { mutableStateOf(StrokeProgress(0, 0)) }
    // Les cases où l'on s'est trompé : ce sont elles, et pas le mot entier, qu'on aura à repasser.
    val missed = remember(key) { mutableStateListOf<Int>() }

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
    var verdict by remember(key) { mutableStateOf<CharacterVerdict?>(null) }
    var failures by remember(key) { mutableIntStateOf(0) }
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

/**
 * Le nécessaire d'une écriture de mémoire : ce que l'essai a donné, de quoi l'effacer, de quoi le
 * faire vérifier, et la porte de sortie quand la reconnaissance se trompe.
 *
 * Le même pour un caractère isolé et pour une case de mot : c'est le même exercice, le même
 * validateur et les mêmes gestes. Les deux en portaient chacun leur copie — quarante lignes qui
 * ne différaient que par ce qu'elles faisaient du verdict.
 *
 * Le verdict est tenu par l'appelant et non ici, parce que c'est lui qui en tire des conclusions
 * différentes : un caractère isolé y lit sa correction et le nombre d'essais de la carte entière,
 * une case y lit de quoi ouvrir la suivante et un compte qui ne vaut que pour elle.
 *
 * `onVerdict(null)` annonce un tracé effacé : il n'y a plus rien à juger, et le rattrapage —
 * qui ne s'offre qu'après un refus — se retire avec lui.
 */
@Composable
private fun FreeWriteControls(
    writing: FreeWriteState,
    mediansJson: String,
    verdict: CharacterVerdict?,
    modelGiven: Boolean,
    onVerdict: (CharacterVerdict?) -> Unit,
    onOverride: () -> Unit
) {
    val medians = remember(mediansJson) { parseMedians(mediansJson) }
    val validator = remember { CharacterValidator() }

    FreeWriteStatus(verdict, writing.strokes.size, modelGiven)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = { writing.undo(); onVerdict(null) },
            enabled = !writing.isEmpty
        ) { Text("Effacer le dernier trait") }
        TextButton(
            onClick = { writing.clear(); onVerdict(null) },
            enabled = !writing.isEmpty
        ) { Text("Tout effacer") }
    }
    Button(
        onClick = { onVerdict(validator.validate(medians, writing.strokes.toList())) },
        enabled = !writing.isEmpty,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
    ) { Text("Vérifier") }
    if (verdict != null) OverrideButton(onOverride)
}

/**
 * Une phrase à trou : le mot manquant se tape au clavier chinois.
 *
 * C'est la seule carte qui ne se trace pas. Elle est donc annoncée comme telle, et le
 * planificateur les regroupe toutes en fin de séance — Android ne permet pas de changer d'IME par
 * programme, l'utilisateur bascule donc lui-même son clavier, une fois.
 *
 * La traduction française est affichée d'emblée : sans elle, plusieurs mots iraient dans le trou
 * et l'exercice n'aurait pas de réponse. Avec elle, le trou n'en a qu'une.
 */
@Composable
private fun ClozeCardContent(loaded: ClozeCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var typed by remember(key) { mutableStateOf("") }
    var attempts by remember(key) { mutableIntStateOf(0) }
    var solved by remember(key) { mutableStateOf(false) }
    var revealed by remember(key) { mutableStateOf(false) }
    val answered = solved || revealed

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        Text(
            loaded.before + (if (answered) loaded.answer else BLANK) + loaded.after,
            fontSize = 30.sp,
            lineHeight = 44.sp,
            textAlign = TextAlign.Center,
            fontWeight = if (answered) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            loaded.french,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (answered) {
            if (revealed && !solved) Text(
                "La réponse était ${loaded.answer}.",
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = attempts,
                hintsUsed = if (revealed) 1 else 0,
                revealed = revealed
            )
        } else {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text("Le mot manquant") },
                singleLine = true,
                isError = attempts > 0,
                supportingText = {
                    Text(
                        if (attempts == 0) "Passez sur votre clavier chinois pour répondre."
                        else "Ce n'est pas le mot attendu — la phrase en demande ${loaded.blankLength}."
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (AnswerNormalizer.chinese(typed) == AnswerNormalizer.chinese(loaded.answer)) solved = true
                    else attempts++
                },
                enabled = typed.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) { Text("Vérifier") }
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}

/** Le trou, assez large pour se voir sans déformer la phrase. */
private const val BLANK = "＿＿"

/**
 * Une carte de prononciation : l'objet est montré, sa lecture est à taper.
 *
 * Le sens français n'est pas affiché tant qu'on cherche. Il ne sert à rien pour répondre — la
 * question porte sur le son, pas sur la traduction — mais il donnerait la moitié d'un rappel
 * qu'on ne demande pas ici, et brouillerait ce que la carte mesure.
 *
 * Un ton manqué reçoit son propre message. C'est l'erreur la plus fréquente et la plus
 * corrigeable : dire « ce n'est pas la lecture attendue » à qui a écrit `wai3` pour `wài`
 * cacherait qu'il n'y avait qu'un chiffre à changer.
 */
@Composable
private fun PinyinCardContent(loaded: PinyinCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    // Le texte est tenu avec son curseur, et non seul : le pavé de tons accentue la syllabe que
    // le curseur désigne, ce qu'un simple `String` ne permet pas de savoir.
    var typed by remember(key) { mutableStateOf(TextFieldValue()) }
    var attempts by remember(key) { mutableIntStateOf(0) }
    // Les essais où seul le ton manquait sont comptés à part : ce n'est pas la même erreur, et la
    // note ne doit pas la facturer au même prix (voir [Attempt.toneSlips]).
    var toneSlips by remember(key) { mutableIntStateOf(0) }
    var verdict by remember(key) { mutableStateOf<PinyinVerdict?>(null) }
    var revealed by remember(key) { mutableStateOf(false) }
    val solved = verdict == PinyinVerdict.Correct
    val answered = solved || revealed

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        AssistChip({}, { Text("Prononciation") })
        Text(loaded.hanzi, fontSize = 56.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

        if (answered) {
            Text(
                loaded.readings.joinToString(" ou ") { PinyinFormatter.display(it) },
                style = MaterialTheme.typography.headlineSmall,
                color = if (solved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
            Text(
                Meanings.summary(loaded.meanings),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = attempts,
                hintsUsed = 0,
                revealed = revealed,
                toneSlips = toneSlips
            )
        } else {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it; verdict = null },
                label = { Text("Prononciation") },
                singleLine = true,
                isError = verdict != null,
                supportingText = {
                    Text(
                        when (verdict) {
                            PinyinVerdict.WrongTone ->
                                "Les syllabes sont bonnes — c'est le ton qui ne va pas. " +
                                    "La moitié du point est gardée."
                            PinyinVerdict.Wrong -> "Ce n'est pas la lecture attendue."
                            else -> "Tapez la syllabe, puis touchez son ton. Le chiffre reste accepté : wai4 vaut wài."
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            TonePad { tone ->
                val edit = PinyinFormatter.applyTone(typed.text, tone, typed.selection.start)
                typed = TextFieldValue(edit.text, TextRange(edit.cursor))
                verdict = null
            }
            Button(
                onClick = {
                    val result = PinyinCheck.check(loaded.readings, typed.text, loaded.hanzi)
                    verdict = result
                    when (result) {
                        PinyinVerdict.Correct -> Unit
                        PinyinVerdict.WrongTone -> toneSlips++
                        PinyinVerdict.Wrong -> attempts++
                    }
                },
                enabled = typed.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) { Text("Vérifier") }
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}

/**
 * Le pavé de tons : les quatre accents, et le neutre qui les retire.
 *
 * Un clavier latin ordinaire ne donne pas `à` sans manœuvre, et le pinyin numéroté — `wai4` — est
 * une convention de saisie qu'on n'écrit nulle part ailleurs. Ces cinq touches posent le ton sur
 * la syllabe qui vient d'être tapée, si bien que la réponse s'écrit comme elle se lit. Le chiffre
 * reste accepté : c'est plus rapide pour qui en a l'habitude, et la correction ne fait pas de
 * différence entre les deux formes.
 *
 * Les touches portent la lettre `a` accentuée plutôt que l'accent seul, qui se lit mal à cette
 * taille, et chacune prend la couleur de son ton — la même que partout ailleurs dans l'application.
 */
@Composable
private fun TonePad(onTone: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
    TONE_KEYS.forEachIndexed { position, label ->
        val tone = position + 1
        OutlinedButton(
            onClick = { onTone(tone) },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            contentPadding = PaddingValues(0.dp)
        ) {
            Text(label, color = toneColor(tone), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
}

/** Les cinq tons dans l'ordre, portés par un `a` : plat, montant, creux, descendant, neutre. */
private val TONE_KEYS = listOf("ā", "á", "ǎ", "à", "a")

/** Vérifications ratées au bout desquelles le modèle revient en filigrane. */
private const val MODEL_AFTER_FAILED_CHECKS = 2

/** Le temps de voir le caractère se terminer avant que le canevas ne se vide. */
internal const val TRACE_HANDOVER_MILLIS = 700L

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
        Phase.DISCOVERY -> when (card.itemType) {
            ItemType.WORD -> "Nouveau mot"
            ItemType.SENTENCE -> "Nouvelle phrase"
            ItemType.CHARACTER -> "Nouveau caractère"
        } to MaterialTheme.colorScheme.primaryContainer
        Phase.VERIFICATION -> "À confirmer" to MaterialTheme.colorScheme.tertiaryContainer
        Phase.REVIEW -> "Révision" to MaterialTheme.colorScheme.secondaryContainer
        Phase.RECOVERY -> "On y revient" to MaterialTheme.colorScheme.errorContainer
        Phase.PRACTICE -> "Révision libre" to MaterialTheme.colorScheme.surfaceVariant
        // Le bandeau dit ce qui se passe, et ce qui se passe est inhabituel : la carte remontre
        // le modèle d'un objet déjà rencontré. Sans cette annonce, on croit à une erreur — « je
        // le connais, pourquoi me le remontre-t-on ? » — là où c'est justement l'inverse.
        Phase.RELEARNING -> "On reprend depuis le début" to MaterialTheme.colorScheme.tertiaryContainer
    }
    AssistChip(onClick = {}, label = { Text(label) }, colors = AssistChipDefaults.assistChipColors(containerColor = container))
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

/**
 * Ce que l'écriture libre a donné, tant que le caractère n'est pas validé.
 *
 * Le nombre de traits attendu n'est jamais annoncé d'avance — ce serait un indice offert — mais
 * il est dit dès qu'un essai échoue dessus : c'est alors la correction la plus utile qui soit.
 */
@Composable
private fun FreeWriteStatus(verdict: CharacterVerdict?, drawnStrokes: Int, modelGiven: Boolean) {
    val error = verdict != null
    val message = when (verdict) {
        // « en compte » se disait du caractère, ce qui laissait croire à une erreur de comptage de
        // l'application quand c'est le découpage qui diffère : 出 s'écrit officiellement en cinq
        // traits, et beaucoup l'écrivent en six sans jamais savoir d'où vient le désaccord.
        is CharacterVerdict.WrongStrokeCount ->
            "Vous avez tracé ${verdict.drawn} trait(s) ; le tracé officiel de ce caractère " +
                "en compte ${verdict.expected}."
        is CharacterVerdict.Rejected -> if (verdict.misplacedStrokes > 0)
            "Pas encore : ${verdict.misplacedStrokes} trait(s) tombent à côté du modèle."
        else "Pas encore : l'ensemble ne ressemble pas assez au modèle."
        else -> if (drawnStrokes == 0) "" else "$drawnStrokes trait(s) tracé(s)"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (message.isNotEmpty()) Text(
            message,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Instruction(
            if (modelGiven) "Le modèle est de nouveau là : repassez dessus, puis vérifiez."
            else "Écrivez le caractère en entier, à votre rythme, puis vérifiez."
        )
    }
}

/**
 * Le rattrapage manuel : « je l'avais juste ».
 *
 * La reconnaissance compare le tracé aux médianes du modèle et se trompe parfois — une écriture
 * penchée, un caractère découpé autrement que le tracé officiel. Sans porte de sortie, il ne
 * reste qu'à s'accuser d'un « Je ne me souviens plus » qui replanifie la carte au plus tôt,
 * pour un caractère qu'on savait écrire.
 *
 * Discret à dessein, et jamais offert avant d'avoir fait vérifier : c'est une correction de
 * l'application, pas un raccourci pour se dispenser d'écrire.
 */
@Composable
private fun OverrideButton(onOverride: () -> Unit) =
    TextButton(onOverride) { Text("C'était juste — valider quand même") }

/** Rappel de ce que le rattrapage a fait, pour qu'une note clémente ne surprenne pas. */
@Composable
private fun OverrideNote() = Text(
    "Validé à la main : la carte compte comme une réussite exacte, sans échec ni indice.",
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.tertiary,
    textAlign = TextAlign.Center
)

/**
 * L'ordre et le sens des traits, quand ils n'étaient pas ceux du modèle.
 *
 * Le caractère est accepté malgré tout : on écrit de mémoire, pas sous dictée. Mais l'ordre des
 * traits est ce que le tracé guidé enseigne, et le taire ici le laisserait dériver sans que rien
 * ne le rappelle jamais.
 */
@Composable
private fun AcceptedNote(verdict: CharacterVerdict?) {
    val accepted = verdict as? CharacterVerdict.Accepted ?: return
    val notes = buildList {
        if (accepted.orderErrors > 0) add("l'ordre des traits n'était pas celui du modèle")
        if (accepted.reversedStrokes > 0) add("${accepted.reversedStrokes} trait(s) tracé(s) à l'envers")
    }
    if (notes.isEmpty()) return
    Text(
        "Caractère reconnu, mais ${notes.joinToString(" et ")}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.tertiary,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun VerdictMessage(verdict: StrokeVerdict?, progress: StrokeProgress) {
    val message = when (verdict) {
        // `strokeIndex` compte les traits déjà acceptés : le numéro annoncé est donc celui du
        // trait à tracer maintenant. Une fois le dernier accepté, il n'y en a plus, et l'annoncer
        // quand même donnait un « Trait 7 sur 6 » le temps que le modèle s'efface.
        null, StrokeVerdict.Accepted ->
            if (progress.isComplete) "Caractère complet"
            else "Trait ${progress.strokeIndex + 1} sur ${progress.total}"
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
 *
 * La carte est enregistrée dès que cette conclusion paraît, et non au moment où « Continuer » est
 * pressé : ce bouton ne fait qu'avancer. Ce qui est fait est fait — quitter la séance sur une
 * correction affichée ne doit pas effacer la carte qu'on vient de travailler.
 */
@Composable
private fun Conclusion(
    loaded: LoadedCard,
    /**
     * Rang de la carte dans la séance. Il est ce qui distingue deux passages : une carte ratée
     * deux fois de suite revient en rattrapage à l'identique, et l'enregistrement du second
     * passage ne partirait pas si rien ne le séparait du premier.
     */
    index: Int,
    viewModel: SessionViewModel,
    /** Révision libre : la carte se corrige comme les autres, mais ne planifie rien. */
    practice: Boolean,
    /** Vérifications ratées sur le caractère entier : ce que la carte a coûté d'essais. */
    failedChecks: Int,
    hintsUsed: Int,
    revealed: Boolean,
    /** Essais où seul le ton manquait : ils comptent pour moitié (voir [Attempt.toneSlips]). */
    toneSlips: Int = 0
) {
    val rating = remember(loaded, failedChecks, hintsUsed, revealed, toneSlips) {
        viewModel.deducedRating(failedChecks, hintsUsed, revealed, toneSlips)
    }
    LaunchedEffect(index, loaded, rating) { viewModel.judge(rating, failedChecks, hintsUsed, toneSlips) }
    val subject = when (loaded.card.itemType) {
        ItemType.WORD -> "le mot"
        ItemType.SENTENCE -> "la phrase"
        ItemType.CHARACTER -> "le caractère"
    }
    val (message, color) = when (rating) {
        Rating.AGAIN -> "À revoir — ${subject} revient avant la fin de la séance." to MaterialTheme.colorScheme.error
        // La note « difficile » ne se mérite plus que par de l'aide prise ou un essai manqué :
        // la lenteur ne compte plus, faute de mesurer la mémoire plutôt que la situation. Le ton
        // manqué a son propre mot : parler d'aide devant une lecture trouvée seul serait faux, et
        // c'est la seule façon de voir que la moitié du point a bien été comptée.
        Rating.HARD -> if (toneSlips > 0 && failedChecks == 0 && hintsUsed == 0)
            "Lecture juste, ton manqué — la moitié du point est gardée." to MaterialTheme.colorScheme.tertiary
        else "Retrouvé, mais avec de l'aide." to MaterialTheme.colorScheme.tertiary
        Rating.GOOD -> "${subject.replaceFirstChar { it.uppercase() }} est juste, du premier coup." to MaterialTheme.colorScheme.secondary
        // Plus jamais déduit : cette note ne se gagnait que par la vitesse. Le cas reste écrit
        // parce qu'une carte peut être relue depuis une sauvegarde qui en porte encore.
        Rating.EASY -> "Sans la moindre hésitation." to MaterialTheme.colorScheme.secondary
    }
    // L'échéance annoncée est celle qui vient d'être **écrite**, et non une simulation refaite
    // ici : reconstruire un état FSRS neuf pour l'occasion promettait un ou deux jours à des
    // cartes replanifiées à trois semaines. Elle arrive avec l'écriture, d'où le temps — bref —
    // pendant lequel il n'y a encore rien à annoncer.
    val sessionState by viewModel.state.collectAsStateWithLifecycle()
    val days = sessionState.nextDueAt?.let {
        java.time.Duration.between(java.time.Instant.now(), it).toDays().coerceAtLeast(1)
    }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(message, color = color, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            when {
                // En révision libre, annoncer une échéance serait mentir : rien n'est replanifié.
                practice -> "Entraînement : votre calendrier de révision reste inchangé"
                // Le temps que l'écriture rende l'échéance. Une ligne vide plutôt qu'un chiffre
                // provisoire : celui d'avant serait faux, et un « … » clignoterait à chaque carte.
                days == null -> ""
                days >= 60 -> "Prochaine révision dans ${days / 30} mois"
                days >= 30 -> "Prochaine révision dans un mois"
                else -> "Prochaine révision dans $days j"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = viewModel::next,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
        ) {
            Text("Continuer")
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
        Text("${state.correct} sur ${state.answered} retrouvés · ${state.secondsSpent / 60} min")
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
