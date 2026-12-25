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
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.AnswerNormalizer
import fr.hanzicoach.ui.LocalHanziColors

/**
 * Une phrase à trou : le mot manquant se touche parmi quatre, puis se tape au clavier chinois.
 *
 * À sa découverte, et tant qu'elle n'est pas maîtrisée, la phrase se complète en touchant le mot
 * parmi quatre étiquettes de même longueur ([ClozeCard.choices]). Un mot refusé reste à sa place,
 * barré en rouge, et l'on choisit parmi les autres ; quand il ne reste que le bon, la carte
 * s'arrête sur « À revoir ». En reprise, il n'y en a que deux : un appui faux est un échec.
 *
 * Maîtrisée, la phrase se complète au clavier chinois. C'est la seule carte qui ne se trace pas.
 * Elle est donc annoncée comme telle, et le planificateur regroupe toutes les phrases en fin de
 * séance — Android ne permet pas de changer d'IME par programme, l'utilisateur bascule donc
 * lui-même son clavier, une fois.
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
    // Les étiquettes déjà refusées, par leur texte : l'ordre des choix n'est pas conservé.
    var rejected by rememberSaveable(key) { mutableStateOf(emptySet<String>()) }
    // Le trou n'accepte qu'un mot, la langue en accepte parfois deux : le rattrapage manuel est
    // la seule réponse honnête à une phrase où l'on avait raison autrement.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
    val answered = solved || revealed
    val colors = LocalHanziColors.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        if (!answered) CardTitle("Complète")
        Text(
            loaded.before + (if (answered) loaded.answer else BLANK) + loaded.after,
            fontSize = 30.sp,
            lineHeight = 44.sp,
            textAlign = TextAlign.Center,
            fontWeight = if (answered) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            "(${loaded.french})",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (answered) {
            if (overridden) OverrideNote()
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = attempts,
                hintsUsed = if (revealed) 1 else 0,
                revealed = revealed
            )
        } else if (loaded.choices.isNotEmpty()) {
            loaded.choices.chunked(CHIPS_PER_ROW).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { choice ->
                        val wrong = choice in rejected
                        OutlinedButton(
                            onClick = {
                                if (AnswerNormalizer.chinese(choice) == AnswerNormalizer.chinese(loaded.answer)) {
                                    solved = true
                                } else {
                                    rejected = rejected + choice
                                    attempts++
                                    // Il ne reste que la bonne réponse : l'appui suivant ne
                                    // mesurerait plus rien, la carte s'arrête sur « À revoir ».
                                    // En reprise, à deux choix, c'est dès le premier appui faux.
                                    if (loaded.choices.count { it !in rejected } <= 1) revealed = true
                                }
                            },
                            enabled = !wrong,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 60.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                choice,
                                fontSize = 28.sp,
                                textAlign = TextAlign.Center,
                                color = if (wrong) colors.red else LocalContentColor.current,
                                textDecoration = if (wrong) TextDecoration.LineThrough else null
                            )
                        }
                    }
                    if (row.size < CHIPS_PER_ROW) Spacer(Modifier.weight(1f))
                }
            }
            if (rejected.isNotEmpty()) OverrideButton {
                rejected = emptySet()
                attempts = 0
                solved = true
                overridden = true
            }
            TextButton({ revealed = true }) { Text("Je ne sais pas") }
        } else {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                label = { Text("Le mot manquant") },
                singleLine = true,
                isError = attempts > 0,
                supportingText = {
                    Text(
                        if (attempts == 0) "Passe sur ton clavier chinois."
                        else "Pas encore : ${loaded.blankLength} caractère${if (loaded.blankLength > 1) "s" else ""} attendu${if (loaded.blankLength > 1) "s" else ""}."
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
            TextButton({ revealed = true }) { Text("Je ne sais pas") }
        }
    }
}

/** Le trou, assez large pour se voir sans déformer la phrase. */
private const val BLANK = "＿＿"

/**
 * Deux étiquettes par rangée, comme sur la maquette : à 28 sp, une demi-largeur de téléphone tient
 * environ quatre caractères. Un mot plus long passe à la ligne dans son étiquette, et les deux
 * étiquettes d'une rangée gardent la même hauteur.
 */
private const val CHIPS_PER_ROW = 2
