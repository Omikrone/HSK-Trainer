package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.teaches
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.tonedPinyin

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
 *
 * **Les propositions ne paraissent qu'à la demande.** Posées d'emblée, elles remplacent le rappel
 * par une reconnaissance : on lit quatre gloses et l'on désigne la plus plausible, sans jamais
 * avoir cherché ce que le caractère veut dire. Le temps de chercher de tête est justement ce que
 * la carte mesure ; les propositions, elles, ne sont là que pour rendre la réponse vérifiable.
 */
@Composable
internal fun RecognitionCardContent(loaded: RecognitionCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var rejected by rememberSaveable(key) { mutableStateOf(emptySet<String>()) }
    var solved by rememberSaveable(key) { mutableStateOf(false) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    // Une carte qui enseigne se joue en deux temps, comme la découverte d'un tracé : on montre
    // d'abord, on demande ensuite. Sans ce premier temps, découvrir un caractère par la
    // reconnaissance revenait à le faire deviner — la carte n'avait jamais rien montré.
    var teaching by rememberSaveable(key) { mutableStateOf(loaded.card.phase.teaches) }
    // Les propositions attendent qu'on les demande : voir l'en-tête.
    var showOptions by rememberSaveable(key) { mutableStateOf(false) }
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
                color = if (solved) LocalHanziColors.current.jade else MaterialTheme.colorScheme.error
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
                when {
                    showOptions && loaded.card.itemType == ItemType.WORD -> "Que veut dire ce mot ?"
                    showOptions -> "Que veut dire ce caractère ?"
                    loaded.card.itemType == ItemType.WORD ->
                        "Que veut dire ce mot ? Cherchez de tête, puis vérifiez."
                    else -> "Que veut dire ce caractère ? Cherchez de tête, puis vérifiez."
                }
            )
            if (!showOptions) {
                Button(
                    onClick = { showOptions = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                ) { Text("Voir les propositions") }
            } else {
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
                // Les gloses viennent d'un dictionnaire : deux propositions disent parfois la même
                // chose, et celle qu'on a écartée était la bonne réponse dite autrement.
                if (rejected.isNotEmpty()) OverrideButton {
                    rejected = emptySet()
                    solved = true
                }
            }
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}
