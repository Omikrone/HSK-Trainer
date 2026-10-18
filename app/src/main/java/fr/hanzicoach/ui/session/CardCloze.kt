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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.AnswerNormalizer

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
internal fun ClozeCardContent(loaded: ClozeCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    var typed by rememberSaveable(key) { mutableStateOf("") }
    var attempts by rememberSaveable(key) { mutableIntStateOf(0) }
    var solved by rememberSaveable(key) { mutableStateOf(false) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    // Le trou n'accepte qu'un mot, la langue en accepte parfois deux : le rattrapage manuel est
    // la seule réponse honnête à une phrase où l'on avait raison autrement.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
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
            if (overridden) OverrideNote()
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
                        else "Ce n'est pas le mot attendu — il en faut un de ${loaded.blankLength} caractère${if (loaded.blankLength > 1) "s" else ""}."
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
            if (attempts > 0) OverrideButton {
                attempts = 0
                solved = true
                overridden = true
            }
            TextButton({ revealed = true }) { Text("Je ne me souviens plus") }
        }
    }
}

/** Le trou, assez large pour se voir sans déformer la phrase. */
private const val BLANK = "＿＿"
