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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.ui.LocalHanziColors

/**
 * Une carte « Retrouver » : le sens est montré, le caractère — ou le mot — est à désigner parmi
 * quatre voisins (deux pour une reprise).
 *
 * Un seul essai, contrairement à la carte « Sens » : c'est ce rappel qui donne sa première note à
 * une nouveauté, et un deuxième choix ne mesurerait plus que l'élimination. Un leurre choisi est
 * redonné avec son propre sens — c'est la confusion qu'on vient de faire, et la voir nommée la
 * défait mieux qu'un simple « faux ».
 *
 * Rien ne passe tout seul à la carte suivante : la correction attend « Continuer ».
 */
@Composable
internal fun RecallCardContent(loaded: RecallCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var picked by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var gaveUp by rememberSaveable(key) { mutableStateOf(false) }
    val choice = picked
    val wrong = choice != null && choice != loaded.answer
    val answered = choice != null || gaveUp
    val colors = LocalHanziColors.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        if (!answered) CardTitle("Lequel ?")
        Text(
            Meanings.summary(loaded.meanings),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )

        if (answered) {
            if (wrong && choice != null) {
                val gloss = loaded.explanations[choice].orEmpty()
                Text(
                    if (gloss.isBlank()) choice else "$choice ($gloss)",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.red,
                    textAlign = TextAlign.Center
                )
            }
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = 0,
                hintsUsed = 0,
                revealed = wrong || gaveUp
            )
        } else {
            // Des caractères, pas des gloses : deux colonnes tiennent toujours, et un mot de
            // quatre caractères se lit encore à cette taille.
            val glyphSize = if (loaded.answer.length <= 1) 40.sp else 28.sp
            loaded.options.chunked(2).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { option ->
                        OutlinedButton(
                            onClick = { picked = option },
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 76.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(option, fontSize = glyphSize, textAlign = TextAlign.Center)
                        }
                    }
                    if (row.size < 2) Spacer(Modifier.weight(1f))
                }
            }
            TextButton({ gaveUp = true }) { Text("Je ne sais pas") }
        }
    }
}
