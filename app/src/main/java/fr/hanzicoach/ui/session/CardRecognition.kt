package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.tonedPinyin

/**
 * Une carte « Sens » : le caractère ou le mot est montré, son sens est à désigner parmi quatre
 * (deux pour une reprise).
 *
 * C'est la carte la plus courte de la séance, et c'est voulu. Elle sert surtout à vérifier les
 * déclarations du triage, qui se comptent par centaines : les faire toutes écrire de mémoire
 * revenait à demander des heures pour confirmer ce qui était déjà su — c'est précisément ce qui
 * faisait déborder la première séance, la carte étant facturée six secondes et en coûtant trente.
 *
 * Les propositions sont posées d'emblée, sur deux colonnes, comme dans la maquette ; des gloses
 * trop longues pour une demi-largeur passent sur une colonne. Une proposition écartée reste
 * affichée, barrée en rouge, et l'on peut en choisir une autre : savoir ce qu'on vient
 * d'éliminer fait partie de ce qu'on apprend, et chaque erreur rend la carte plus difficile
 * (voir [Conclusion]). Le sens n'est jamais écrit à côté du caractère avant la réponse : il la
 * donnerait. Il paraît dans le panneau de correction.
 *
 * Quand il ne reste plus que la bonne réponse, la carte s'arrête sur « À revoir » : l'appui qui
 * restait ne mesurait plus rien. Sur une reprise à deux choix, c'est ce qui fait d'une erreur un
 * échec, et non une réussite « après une erreur ».
 */
@Composable
internal fun RecognitionCardContent(loaded: RecognitionCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var rejected by rememberSaveable(key) { mutableStateOf(emptySet<String>()) }
    var solved by rememberSaveable(key) { mutableStateOf(false) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    // Une carte qui enseigne montre d'abord. Sans ce premier temps, découvrir un caractère par
    // la reconnaissance revenait à le faire deviner — la carte n'avait jamais rien montré. Un
    // ré-enseignement demande ensuite ; une découverte s'arrête là (le « Retrouver » suit).
    var teaching by rememberSaveable(key) { mutableStateOf(loaded.card.phase.teaches) }
    val answered = solved || revealed
    val colors = LocalHanziColors.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        if (!teaching && !answered) CardTitle("Quel sens ?")
        Text(loaded.glyph, fontSize = 96.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

        if (teaching) {
            Text(tonedPinyin(loaded.pinyin), style = MaterialTheme.typography.headlineSmall)
            Text(
                "(${Meanings.summary(loaded.meanings).ifBlank { loaded.answer }})",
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
            Button(
                onClick = {
                    if (loaded.card.phase == Phase.DISCOVERY) {
                        // Découverte : voir suffit ce jour-là, sans question ni note — le
                        // « Retrouver » de quelques cartes plus loin pose la première. La carte
                        // est close (le caractère est vu) et la séance avance du même appui.
                        viewModel.judge(Rating.GOOD, failedChecks = 0, hintsUsed = 0)
                        viewModel.next()
                    } else {
                        teaching = false
                        viewModel.restartClock()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) { Text("Continuer") }
        } else if (answered) {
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
            val perRow = if (loaded.options.all { it.length <= TWO_COLUMNS_MAX_LENGTH }) 2 else 1
            loaded.options.chunked(perRow).forEach { row ->
                // Les deux boutons d'une rangée prennent la hauteur du plus haut.
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { option ->
                        val wrong = option in rejected
                        OutlinedButton(
                            onClick = {
                                if (option == loaded.answer) solved = true
                                else {
                                    rejected = rejected + option
                                    if (loaded.options.size - rejected.size <= 1) revealed = true
                                }
                            },
                            enabled = !wrong,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 54.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                option,
                                textAlign = TextAlign.Center,
                                color = if (wrong) colors.red else LocalContentColor.current,
                                textDecoration = if (wrong) TextDecoration.LineThrough else null
                            )
                        }
                    }
                    if (row.size < perRow) Spacer(Modifier.weight(1f))
                }
            }
            // Les gloses viennent d'un dictionnaire : deux propositions disent parfois la même
            // chose, et celle qu'on a écartée était la bonne réponse dite autrement.
            if (rejected.isNotEmpty()) OverrideButton {
                rejected = emptySet()
                solved = true
            }
            TextButton({ revealed = true }) { Text("Je ne sais pas") }
        }
    }
}

/** Longueur au-delà de laquelle une glose se lit mal sur une demi-largeur d'écran. */
private const val TWO_COLUMNS_MAX_LENGTH = 24
