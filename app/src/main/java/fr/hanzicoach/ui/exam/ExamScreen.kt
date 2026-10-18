package fr.hanzicoach.ui.exam

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import fr.hanzicoach.domain.ExamPaper
import fr.hanzicoach.domain.ExamPart
import fr.hanzicoach.domain.ExamQuestion
import fr.hanzicoach.ui.formatGoalDate

/**
 * Le HSK blanc : trente questions de compréhension écrite, vingt minutes, aucune correction avant
 * la remise.
 *
 * Un écran à part, et non un troisième mode de séance. Tout le pipeline d'une séance est bâti sur
 * la correction immédiate — la carte est notée dès la réponse, le cahier d'écriture s'ouvre sur
 * une erreur, le rattrapage manuel attend celui qu'on vient de refuser. Un examen les veut tous
 * absents, et les rendre conditionnels dans `SessionScreen` aurait coûté plus cher, en lignes
 * comme en risque de régression, que cet écran qui ne connaît que le catalogue.
 *
 * La navigation est libre entre les questions, comme au vrai examen : on saute ce qui bloque et
 * on y revient. Ce que l'épreuve mesure, c'est ce qu'on sait, pas la capacité à répondre dans
 * l'ordre.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScreen(
    level: Int,
    onClose: () -> Unit,
    runId: Int = 0,
    viewModel: ExamViewModel = viewModel(factory = ExamViewModel.Factory)
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, runId) { viewModel.start(level, runId) }
    // L'état du modèle, pas celui que l'écran a reçu : rouvert après une décision, l'écran lit
    // encore `decided` de la copie précédente le temps d'une image, et se refermait aussitôt.
    LaunchedEffect(state.decided) { if (viewModel.state.value.decided) onClose() }

    var confirming by remember { mutableStateOf(false) }
    // Le retour du téléphone fait ce que fait la flèche : il demande avant d'abandonner une copie
    // en cours, et ferme le reste. Sans lui, il quittait l'application chronomètre courant.
    BackHandler {
        if (state.outcome == null && state.paper?.isEmpty == false) confirming = true
        else { viewModel.abandon(); onClose() }
    }

    if (state.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val paper = state.paper
    if (paper == null || paper.isEmpty) {
        // Le seul cas est un catalogue trop pauvre pour ce niveau. Le dire vaut mieux que de
        // poser trois questions et d'annoncer un score sur trois comme s'il valait quelque chose.
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Examen indisponible", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Le catalogue ne contient pas assez de phrases de ce niveau pour composer une " +
                    "épreuve complète.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClose) { Text("Retour") }
        }
        return
    }

    state.outcome?.let { outcome ->
        ExamResult(
            level = state.level,
            score = outcome.score,
            passed = outcome.passed,
            correct = outcome.correct,
            total = outcome.total,
            byPart = outcome.byPart,
            totalByPart = outcome.totalByPart,
            timedOut = state.timedOut,
            nextLevel = state.nextLevel,
            nextEpochDay = state.nextLevelEpochDay,
            onAimNext = viewModel::aimNext,
            onConsolidate = viewModel::consolidate,
            onClose = onClose
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("HSK ${state.level} blanc", style = MaterialTheme.typography.titleMedium)
                        state.question?.let {
                            Text(
                                "${it.part.chinese} · ${it.part.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton({ confirming = true }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Quitter")
                    }
                },
                actions = { Countdown(state.secondsLeft) },
                windowInsets = WindowInsets(0)
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        { (state.index + 1f) / state.total },
                        Modifier.fillMaxWidth()
                    )
                    Text(
                        "Question ${state.index + 1} sur ${state.total} · " +
                            "${state.answered} répondue${if (state.answered > 1) "s" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::previous,
                            enabled = state.index > 0,
                            modifier = Modifier.weight(1f)
                        ) { Text("Précédente") }
                        if (state.isLast) Button(
                            onClick = { viewModel.submit() },
                            modifier = Modifier.weight(1f)
                        ) { Text("Rendre la copie") }
                        else Button(
                            onClick = viewModel::next,
                            modifier = Modifier.weight(1f)
                        ) { Text("Suivante") }
                    }
                }
            }
        }
    ) { padding ->
        state.question?.let { question ->
            Question(
                question = question,
                selected = state.answers.getOrNull(state.index),
                onSelect = viewModel::answer,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
        }
    }

    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Abandonner l'examen ?") },
        text = { Text("La copie ne sera pas corrigée et rien ne sera enregistré.") },
        confirmButton = {
            TextButton(onClick = { confirming = false; viewModel.abandon(); onClose() }) { Text("Abandonner") }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text("Continuer l'examen") }
        }
    )
}

/**
 * Le temps restant.
 *
 * Il vire au rouge sur la dernière minute et pas avant : un chronomètre alarmant tout du long
 * cesse d'être un signal.
 */
@Composable
private fun Countdown(secondsLeft: Int) = Text(
    "%d:%02d".format(secondsLeft / 60, secondsLeft % 60),
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    color = if (secondsLeft <= 60) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.padding(end = 16.dp)
)

@Composable
private fun Question(
    question: ExamQuestion,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) = Column(
    modifier.verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp)
) {
    Text(
        question.part.instruction,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Card(Modifier.fillMaxWidth()) {
        Text(
            question.prompt,
            // Le chinois est posé grand : c'est ce qu'il y a à lire, et une phrase à trou se
            // déchiffre caractère par caractère.
            fontSize = if (question.part == ExamPart.TRUE_FALSE) 20.sp else 26.sp,
            lineHeight = if (question.part == ExamPart.TRUE_FALSE) 30.sp else 38.sp,
            modifier = Modifier.padding(20.dp)
        )
    }
    question.options.forEachIndexed { index, option ->
        val chosen = index == selected
        OutlinedCard(
            colors = CardDefaults.outlinedCardColors(
                containerColor = if (chosen) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surface,
                contentColor = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface
            ),
            onClick = { onSelect(index) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(16.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RadioButton(selected = chosen, onClick = { onSelect(index) })
                Text(option, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/**
 * Le verdict.
 *
 * Il dit son score, et il dit surtout ce qu'il ne mesure pas. Un « HSK 1 réussi » affiché sans
 * réserve laisserait croire à une préparation complète, alors que la moitié orale de l'examen
 * officiel n'a jamais été posée : mieux vaut un blanc qui connaît ses limites qu'un blanc qui
 * rassure à tort.
 */
@Composable
private fun ExamResult(
    level: Int,
    score: Int,
    passed: Boolean,
    correct: Int,
    total: Int,
    byPart: Map<ExamPart, Int>,
    totalByPart: Map<ExamPart, Int>,
    timedOut: Boolean,
    nextLevel: Int?,
    nextEpochDay: Long,
    onAimNext: () -> Unit,
    onConsolidate: () -> Unit,
    onClose: () -> Unit
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp)
) {
    Spacer(Modifier.height(12.dp))
    Text(
        if (passed) "HSK $level blanc réussi" else "HSK $level blanc manqué",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    Text(
        "$score / 100",
        style = MaterialTheme.typography.displayMedium,
        color = if (passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    )
    Text(
        "$correct bonne${if (correct > 1) "s" else ""} réponse${if (correct > 1) "s" else ""} " +
            "sur $total · barre à ${ExamPaper.PASS_MARK}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (timedOut) Text(
        "Le temps est écoulé : la copie a été rendue en l'état.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center
    )

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExamPart.entries.forEach { part ->
                val out = totalByPart[part] ?: 0
                if (out == 0) return@forEach
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${part.chinese} · ${part.label}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${byPart[part] ?: 0} / $out",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    Text(
        "Le vrai examen compte autant de compréhension orale, que cette application ne teste pas.",
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    if (passed && nextLevel != null) {
        Button(onAimNext, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Text("Viser le HSK $nextLevel")
        }
        Text(
            "Date tenable à votre durée de séance actuelle : ${formatGoalDate(nextEpochDay)}. " +
                "Elle se change à tout moment dans les paramètres.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onConsolidate, Modifier.fillMaxWidth()) {
            Text("Rester sur le HSK $level")
        }
    } else {
        Button(onClose, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Retour") }
        if (!passed) Text(
            "Les révisions continuent, et le blanc se repasse autant de fois que voulu : " +
                "les questions sont retirées à chaque fois.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
