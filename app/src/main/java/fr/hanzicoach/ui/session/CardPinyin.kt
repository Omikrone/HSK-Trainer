package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.Meanings
import fr.hanzicoach.domain.PinyinCheck
import fr.hanzicoach.domain.PinyinFormatter
import fr.hanzicoach.domain.PinyinVerdict
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.toneColor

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
internal fun PinyinCardContent(loaded: PinyinCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    // Le texte est tenu avec son curseur, et non seul : le pavé de tons accentue la syllabe que
    // le curseur désigne, ce qu'un simple `String` ne permet pas de savoir.
    var typed by rememberSaveable(key, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var attempts by rememberSaveable(key) { mutableIntStateOf(0) }
    // Les essais où seul le ton manquait sont comptés à part : ce n'est pas la même erreur, et la
    // note ne doit pas la facturer au même prix (voir [Attempt.toneSlips]).
    var toneSlips by rememberSaveable(key) { mutableIntStateOf(0) }
    var verdict by rememberSaveable(key) { mutableStateOf<PinyinVerdict?>(null) }
    var revealed by rememberSaveable(key) { mutableStateOf(false) }
    // La lecture a été trouvée au moins une fois, le ton fût-il resté faux : c'est ce qui empêche
    // la carte de retomber à « à revoir » quand elle se termine par un abandon ou par un essai de
    // trop (voir [Attempt.readingFound]).
    var readingFound by rememberSaveable(key) { mutableStateOf(false) }
    // La correction ne connaît que les lectures du catalogue : celle qu'elle refuse à tort se
    // rattrape à la main, comme un tracé refusé à tort.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
    val solved = verdict == PinyinVerdict.Correct || overridden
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
                color = if (solved) LocalHanziColors.current.jade else MaterialTheme.colorScheme.error
            )
            Text(
                Meanings.summary(loaded.meanings),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            if (overridden) OverrideNote()
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = attempts,
                hintsUsed = 0,
                revealed = revealed,
                toneSlips = toneSlips,
                readingFound = readingFound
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
                        PinyinVerdict.Correct -> readingFound = true
                        // Les syllabes étaient bonnes : la carte ne pourra plus retomber à rien,
                        // même si le ton ne vient jamais.
                        PinyinVerdict.WrongTone -> { toneSlips++; readingFound = true }
                        PinyinVerdict.Wrong -> attempts++
                    }
                },
                enabled = typed.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) { Text("Vérifier") }
            // `verdict` non nul et non juste : la réponse vient d'être refusée, et c'est ce refus
            // que le rattrapage conteste. Il efface les essais comme sur une carte d'écriture —
            // ce qu'il constate, c'est que la lecture était sue.
            if (verdict != null && verdict != PinyinVerdict.Correct) OverrideButton {
                attempts = 0
                toneSlips = 0
                overridden = true
            }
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
