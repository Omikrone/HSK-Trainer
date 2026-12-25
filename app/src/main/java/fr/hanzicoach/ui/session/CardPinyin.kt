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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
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
 * Une carte de prononciation : l'objet est montré, sa lecture est à trouver.
 *
 * Le sens français suit l'objet entre parenthèses, comme partout dans l'application : il ne donne
 * pas la lecture, et un mot chinois sans sa traduction n'apprend rien (maquette, carte « Son »).
 *
 * Tant que le ton est fragile, la lecture se touche parmi quatre qui ne diffèrent que par l'accent :
 * c'est la carte « Son » (voir [PinyinCard.choices]). Une lecture refusée reste à sa place, barrée
 * en rouge, et l'on choisit parmi les autres ; quand il ne reste que la bonne, la carte s'arrête sur
 * « À revoir ». Les lectures restent sans couleur : c'est l'accent qu'on regarde. En reprise, il
 * n'y en a que deux, la bonne et la même au ton près : un appui faux est un échec, comme sur la
 * carte « Sens » à deux choix.
 *
 * Une fois le ton consolidé, la lecture se tape : c'est la carte « Pinyin ». Un accent manqué y
 * reçoit son propre message (« Presque »). C'est l'erreur la plus fréquente et la plus corrigeable :
 * dire « pas encore » à qui a écrit `wai3` pour `wài` cacherait qu'il n'y avait qu'un chiffre à
 * changer. Aucun message ne décrit les tons : l'accent et la couleur suffisent.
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
    // trop (voir [Attempt.readingFound]). Au clavier seulement : parmi des choix, les lettres sont
    // données, les trouver ne prouve rien.
    var readingFound by rememberSaveable(key) { mutableStateOf(false) }
    // Les lectures proposées déjà refusées : elles restent affichées, barrées, mais ne se touchent
    // plus. Ce sont des lectures et non des positions, car l'ordre des choix n'est pas conservé.
    var rejected by rememberSaveable(key) { mutableStateOf(emptySet<String>()) }
    // La correction ne connaît que les lectures du catalogue : celle qu'elle refuse à tort se
    // rattrape à la main, comme un tracé refusé à tort.
    var overridden by rememberSaveable(key) { mutableStateOf(false) }
    val solved = verdict == PinyinVerdict.Correct || overridden
    val answered = solved || revealed
    val colors = LocalHanziColors.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card)
        // Les lectures proposées ont toutes les mêmes lettres : la question ne porte que sur le ton.
        if (!answered) CardTitle(if (loaded.choices.isNotEmpty()) "Quel ton ?" else "Quel pinyin ?")
        Text(loaded.hanzi, fontSize = 56.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        val gloss = Meanings.first(loaded.meanings)
        if (!answered && gloss.isNotBlank()) Text(
            "($gloss)",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (answered) {
            // La lecture et le sens sont redonnés par le panneau de correction : rien à répéter ici.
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
        } else if (loaded.choices.isNotEmpty()) {
            // Les lectures ont les mêmes lettres : deux par rangée si elles tiennent sur une
            // demi-largeur, l'une sous l'autre sinon. Une syllabe coupée en deux se lirait mal.
            val perRow = if (loaded.choices.all { PinyinFormatter.display(it).length <= CHOICES_SIDE_BY_SIDE_MAX_LENGTH }) 2 else 1
            loaded.choices.chunked(perRow).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { choice ->
                        val wrong = choice in rejected
                        OutlinedButton(
                            onClick = {
                                if (PinyinCheck.check(loaded.readings, choice, loaded.hanzi) == PinyinVerdict.Correct) {
                                    verdict = PinyinVerdict.Correct
                                } else {
                                    // Un appui faux compte comme un essai refusé, non comme un
                                    // accent manqué : toutes les lectures ont les mêmes lettres,
                                    // l'accent est la seule chose demandée.
                                    rejected = rejected + choice
                                    attempts++
                                    // Il ne reste que la bonne réponse : l'appui suivant ne
                                    // mesurerait plus rien, la carte s'arrête sur « À revoir ».
                                    if (loaded.choices.count { it !in rejected } <= 1) revealed = true
                                }
                            },
                            enabled = !wrong,
                            modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 54.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                PinyinFormatter.display(choice),
                                fontSize = 22.sp,
                                textAlign = TextAlign.Center,
                                color = if (wrong) colors.red else LocalContentColor.current,
                                textDecoration = if (wrong) TextDecoration.LineThrough else null
                            )
                        }
                    }
                    if (row.size < perRow) Spacer(Modifier.weight(1f))
                }
            }
            // Le catalogue peut ignorer une lecture juste (un ton neutre facultatif, l'autre
            // lecture d'un caractère qui en a deux) : la refuser à tort se rattrape à la main.
            if (rejected.isNotEmpty()) OverrideButton {
                rejected = emptySet()
                attempts = 0
                overridden = true
            }
            TextButton({ revealed = true }) { Text("Je ne sais pas") }
        } else {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it; verdict = null },
                label = { Text("Pinyin") },
                singleLine = true,
                isError = verdict != null,
                supportingText = {
                    Text(
                        when (verdict) {
                            PinyinVerdict.WrongTone -> "Presque : l'accent n'est pas le bon."
                            PinyinVerdict.Wrong -> "Pas encore."
                            else -> "Tape, puis touche l'accent. wai4 = wài."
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
            TextButton({ revealed = true }) { Text("Je ne sais pas") }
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

/** Les cinq accents dans l'ordre des chiffres 1 à 5, portés par un `a` (le dernier : sans accent). */
private val TONE_KEYS = listOf("ā", "á", "ǎ", "à", "a")

/**
 * Longueur au-delà de laquelle les lectures proposées passent l'une sous l'autre : à 22 sp, une
 * demi-largeur de téléphone tient environ huit lettres (« báitiān » oui, « zhōngguórén » non).
 */
private const val CHOICES_SIDE_BY_SIDE_MAX_LENGTH = 8
