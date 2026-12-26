package fr.hanzicoach.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.CharacterValidator
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.DailySessionPlanner
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.Skill
import fr.hanzicoach.domain.StrokeVerdict
import fr.hanzicoach.domain.StudyDay
import fr.hanzicoach.ui.LocalHanziColors
import fr.hanzicoach.ui.SpeakButton
import fr.hanzicoach.ui.tonedPinyin

/**
 * Les deux temps d'une carte de découverte : on repasse sur le modèle, puis on écrit de mémoire.
 * Un mot neuf suit le même chemin qu'un caractère neuf, case après case.
 *
 * On passe de l'un à l'autre par « Continuer », jamais tout seul : le canevas qui se vidait sept
 * dixièmes de seconde après le dernier trait ne laissait pas le temps de voir qu'on avait réussi.
 *
 * La V1 en faisait trois onglets à choisir soi-même — « Regarder », « Repasser », « Seul » —, si
 * bien qu'on pouvait valider un nouveau caractère sans jamais l'avoir écrit, et que rien
 * n'indiquait quand passer à la suite.
 */
internal enum class DiscoveryStage { TRACE, FREE }

/**
 * Le canevas de repassage (maquette : « pad »). Une fois le caractère repassé en entier
 * ([won]), la réussite se voit sur lui et reste affichée : caractère en jade, cadre jade sur
 * fond jade pâle, pastille ✓ dans le coin — jusqu'à ce que l'appelant passe à la suite.
 */
@Composable
internal fun TracePad(
    strokesJson: String,
    mediansJson: String,
    attemptKey: Any,
    won: Boolean,
    onProgress: (StrokeProgress) -> Unit,
    modifier: Modifier = Modifier
) {
    WonFrame(won = won, modifier = modifier, description = "Tracé réussi") {
        StrokeCanvas(
            strokesJson = strokesJson,
            mediansJson = mediansJson,
            mode = GuideMode.TRACE,
            showHint = true,
            onProgress = onProgress,
            attemptKey = attemptKey,
            doneColor = LocalHanziColors.current.jade
        )
    }
}

/**
 * Le cadre d'un canevas d'écriture (largeur bornée à 360 dp). Quand [won], la réussite se voit sur
 * le canevas lui-même et y reste : cadre jade sur fond jade pâle, pastille ✓ dans le coin.
 */
@Composable
internal fun WonFrame(
    won: Boolean,
    modifier: Modifier = Modifier,
    description: String = "Réussi",
    content: @Composable () -> Unit
) {
    val colors = LocalHanziColors.current
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .widthIn(max = 360.dp)
            .then(
                if (won) Modifier.border(2.dp, colors.jade, shape).clip(shape).background(colors.jadeSoft)
                else Modifier
            )
    ) {
        content()
        if (won) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(36.dp)
                    .background(colors.jade, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = description,
                    tint = colors.paper,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** Sous un tracé réussi : le mot de la réussite, et le bouton qui seul fait passer à la suite. */
@Composable
internal fun TraceWon(label: String = "✓ Bien tracé", onContinue: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = LocalHanziColors.current.jade
    )
    Button(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) { Text("Continuer") }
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
 *
 * « Indice » (maquette) fait paraître le modèle en filigrane. Il n'est offert que tant que le
 * modèle n'est pas déjà là, et l'appelant le compte comme une aide : la carte vaudra au mieux
 * « difficile ».
 */
@Composable
internal fun FreeWriteControls(
    writing: FreeWriteState,
    mediansJson: String,
    verdict: CharacterVerdict?,
    modelGiven: Boolean,
    onVerdict: (CharacterVerdict?) -> Unit,
    onOverride: () -> Unit,
    onHint: (() -> Unit)? = null
) {
    val medians = remember(mediansJson) { parseMedians(mediansJson) }
    val validator = remember { CharacterValidator() }

    FreeWriteStatus(verdict, writing.strokes.size, modelGiven)
    // Trois gestes courts sur une ligne : l'intitulé long d'avant (« Effacer le dernier trait »)
    // poussait « Tout effacer » sur deux lignes dès qu'un téléphone était étroit.
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = { writing.undo(); onVerdict(null) },
            enabled = !writing.isEmpty
        ) { Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Effacer le dernier trait") }
        TextButton(
            onClick = { writing.clear(); onVerdict(null) },
            enabled = !writing.isEmpty
        ) { Text("Effacer") }
        if (onHint != null && !modelGiven) TextButton(onClick = onHint) { Text("Indice") }
    }
    Button(
        onClick = { onVerdict(validator.validate(medians, writing.strokes.toList())) },
        enabled = !writing.isEmpty,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
    ) { Text("Vérifier") }
    if (verdict != null) OverrideButton(onOverride)
}

/** Vérifications ratées au bout desquelles le modèle revient en filigrane. */
internal const val MODEL_AFTER_FAILED_CHECKS = 2

/**
 * Le temps de voir le caractère se terminer avant que le canevas ne se vide. Ne sert plus qu'au
 * cahier d'entraînement libre ([ModelPractice]) : une carte, elle, attend « Continuer ».
 */
internal const val TRACE_HANDOVER_MILLIS = 700L

@Composable
internal fun Instruction(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    textAlign = TextAlign.Center,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

/** La question de la carte, en deux ou trois mots : « Quel sens ? », « Complète »… (maquette). */
@Composable
internal fun CardTitle(text: String) = Text(
    text,
    fontSize = 19.sp,
    fontWeight = FontWeight.ExtraBold,
    textAlign = TextAlign.Center
)

/**
 * L'étiquette de l'exercice, en haut de la carte : un mot, une couleur par exercice (maquette).
 * Une reprise — erreur qui revient, ou objet réappris depuis le début — porte le rouge et un bord
 * pointillé, pour qu'on ne la prenne pas pour une répétition sans raison.
 *
 * [pairs] vient de la carte affichée, et non de [fr.hanzicoach.domain.Card.pairs] : faute de
 * voisins à relier, des paires demandées retombent sur un « Sens » parmi quatre, qui ne doit pas
 * porter l'étiquette « Paires ».
 */
@Composable
internal fun PhaseLabel(card: fr.hanzicoach.domain.Card, pairs: Boolean = false) {
    val colors = LocalHanziColors.current
    val reprise = card.phase == Phase.RECOVERY || card.phase == Phase.RELEARNING
    val (label, color) = when (card.phase) {
        Phase.DISCOVERY -> "Découvrir" to colors.discover
        Phase.RECALL -> "Retrouver" to colors.find
        Phase.RECOVERY, Phase.RELEARNING -> "Reprise" to colors.red
        Phase.VERIFICATION, Phase.REVIEW, Phase.PRACTICE -> when (card.skill) {
            Skill.RECOGNITION -> if (pairs) "Paires" to colors.pairs else "Sens" to colors.meaning
            // Choisie parmi quatre, la lecture est un « Son » ; tapée, c'est un « Pinyin ».
            Skill.TONE -> (if (card.choices) "Son" else "Pinyin") to colors.sound
            Skill.WRITING, Skill.WORD_PRODUCTION -> "Écrire" to colors.write
            Skill.CLOZE -> "Phrase" to colors.sentence
        }
    }
    // Le pointillé se trace par-dessus le fond : dessiné dessous, le fond teinté le recouvrait.
    val dashed = if (!reprise) Modifier else Modifier.drawWithContent {
        drawContent()
        val width = 1.5.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(width / 2, width / 2),
            size = Size(size.width - width, size.height - width),
            cornerRadius = CornerRadius(14.dp.toPx() - width / 2),
            style = Stroke(
                width = width,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            )
        )
    }
    Surface(modifier = dashed, shape = RoundedCornerShape(14.dp), color = colors.tint(color)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

/**
 * Ce que l'écriture libre a donné, tant que le caractère n'est pas validé.
 *
 * Le nombre de traits attendu n'est jamais annoncé d'avance — ce serait un indice offert — mais
 * il est dit dès qu'un essai échoue dessus : c'est alors la correction la plus utile qui soit.
 */
@Composable
internal fun FreeWriteStatus(verdict: CharacterVerdict?, drawnStrokes: Int, modelGiven: Boolean) {
    val error = verdict != null
    val message = when (verdict) {
        // « en compte » se disait du caractère, ce qui laissait croire à une erreur de comptage de
        // l'application quand c'est le découpage qui diffère : 出 s'écrit officiellement en cinq
        // traits, et beaucoup l'écrivent en six sans jamais savoir d'où vient le désaccord.
        is CharacterVerdict.WrongStrokeCount ->
            "${verdict.drawn} trait(s) tracé(s) ; le tracé officiel en compte ${verdict.expected}."
        is CharacterVerdict.Rejected -> if (verdict.misplacedStrokes > 0)
            "Pas encore : ${verdict.misplacedStrokes} trait(s) à côté."
        else "Pas encore : trop loin du modèle."
        else -> if (drawnStrokes == 0) "" else "$drawnStrokes trait(s)"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (message.isNotEmpty()) Text(
            message,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (modelGiven) Instruction("Repasse sur le modèle, puis vérifie.")
    }
}

/**
 * Le rattrapage manuel : « je l'avais juste ».
 *
 * Toute correction automatique se trompe, et pas seulement celle des tracés. La reconnaissance
 * d'écriture bute sur une main penchée ou sur un caractère découpé autrement que le modèle ; la
 * correction du pinyin ne connaît que les lectures du catalogue ; les gloses françaises de la
 * carte de reconnaissance viennent d'un dictionnaire, si bien que deux propositions disent
 * parfois la même chose ; et une phrase à trou accepte un seul mot là où la langue en accepte
 * deux. Sans porte de sortie, il ne reste qu'à s'accuser d'un « Je ne sais pas » qui
 * replanifie au plus tôt une carte qu'on savait. Elle est donc offerte par toutes les cartes,
 * et non par les seules cartes d'écriture.
 *
 * Discret à dessein, et jamais offert avant d'avoir fait vérifier : c'est une correction de
 * l'application, pas un raccourci pour se dispenser de répondre.
 */
@Composable
internal fun OverrideButton(onOverride: () -> Unit) =
    TextButton(onOverride) { Text("C'était juste") }

/** Rappel de ce que le rattrapage a fait, pour qu'une note clémente ne surprenne pas. */
@Composable
internal fun OverrideNote() = Text(
    "Validé à la main.",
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
internal fun AcceptedNote(verdict: CharacterVerdict?) {
    val accepted = verdict as? CharacterVerdict.Accepted ?: return
    val notes = buildList {
        if (accepted.orderErrors > 0) add("ordre des traits différent du modèle")
        if (accepted.reversedStrokes > 0) add("${accepted.reversedStrokes} trait(s) à l'envers")
    }
    if (notes.isEmpty()) return
    Text(
        "Reconnu, mais ${notes.joinToString(" et ")}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.tertiary,
        textAlign = TextAlign.Center
    )
}

@Composable
internal fun VerdictMessage(verdict: StrokeVerdict?, progress: StrokeProgress) {
    val message = when (verdict) {
        // `strokeIndex` compte les traits déjà acceptés : le numéro annoncé est donc celui du
        // trait à tracer maintenant. Une fois le dernier accepté, il n'y en a plus, et l'annoncer
        // quand même donnait un « Trait 7 sur 6 » le temps que le modèle s'efface.
        null, StrokeVerdict.Accepted ->
            if (progress.isComplete) "Caractère complet"
            else "Trait ${progress.strokeIndex + 1} sur ${progress.total}"
        StrokeVerdict.WrongDirection -> "Dans l'autre sens"
        is StrokeVerdict.WrongOrder -> "Bon trait, mais il vient plus tard"
        StrokeVerdict.TooFar -> "Pas tout à fait : pars du point orange"
    }
    val color = if (verdict == null || verdict == StrokeVerdict.Accepted)
        MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    Text(message, color = color, textAlign = TextAlign.Center)
}

/**
 * Fin de carte : le panneau de correction, puis « Continuer ».
 *
 * Le panneau dit « ✓ Juste » ou « À revoir », redonne la réponse — caractères, pinyin et
 * (français) — puis, d'une ligne chacun, pourquoi la carte compte comme difficile ou facile et
 * quand elle revient. La note FSRS n'est pas demandée : elle est déduite de ce que la carte a
 * mesuré (essais ratés, indices, aide et, en révision, la vitesse d'une réponse sans faute).
 *
 * La carte est enregistrée dès que ce panneau paraît, et non au moment où « Continuer » est
 * pressé : ce bouton ne fait qu'avancer, et rien n'avance sans lui. Ce qui est fait est fait —
 * quitter la séance sur une correction affichée ne doit pas effacer la carte qu'on vient de
 * travailler.
 */
@Composable
internal fun Conclusion(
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
    /** Essais presque justes, où seul l'accent manquait : ils comptent pour moitié (voir [Attempt.toneSlips]). */
    toneSlips: Int = 0,
    /** Les syllabes ont été trouvées : la carte ne descend pas plus bas (voir [Attempt.readingFound]). */
    readingFound: Boolean = false
) {
    val rating = remember(loaded, failedChecks, hintsUsed, revealed, toneSlips, readingFound) {
        viewModel.deducedRating(failedChecks, hintsUsed, revealed, toneSlips, readingFound)
    }
    LaunchedEffect(index, loaded, rating) { viewModel.judge(rating, failedChecks, hintsUsed, toneSlips, revealed) }
    val colors = LocalHanziColors.current
    // « À revoir » dès que la réponse a été donnée, même quand la carte garde la moitié du
    // point (syllabes trouvées) : l'utilisateur n'a pas trouvé seul.
    val missed = rating == Rating.AGAIN || revealed
    val accent = if (missed) colors.red else colors.jade

    // La réponse, pour toutes les cartes : caractères, pinyin, (français). Pour une phrase à
    // trous, c'est le mot masqué : son sens n'est montré qu'ici, il aurait donné la réponse.
    val (hanzi, reading, french) = loaded.shownAnswer()
    val tonedReading = tonedPinyin(reading)
    val answerLine = buildAnnotatedString {
        withStyle(SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold)) { append(hanzi) }
        if (reading.isNotBlank()) {
            append("  ")
            append(tonedReading)
        }
        if (french.isNotBlank()) append("  ($french)")
    }

    // Pourquoi « difficile » ou « facile ». « Difficile » ne se mérite que par de l'aide prise ou
    // un essai manqué : la lenteur ne fait jamais baisser la note. « Facile » ne se mérite que
    // par une réponse juste, sans aide et rapide, en révision seulement. Une lecture presque
    // juste (syllabes trouvées) a son propre mot : parler d'aide devant elle serait faux. Une
    // reprise n'est pas notée (seule la 1re réponse du jour compte) : lui annoncer une note
    // serait faux aussi.
    val why = when {
        loaded.card.phase == Phase.RECOVERY -> null
        rating == Rating.EASY -> "Rapide → facile"
        rating != Rating.HARD -> null
        toneSlips > 0 || readingFound -> "Presque → difficile"
        failedChecks == 1 -> "Après une erreur → difficile"
        failedChecks > 1 -> "Après $failedChecks erreurs → difficile"
        hintsUsed > 0 -> "Avec indice → difficile"
        else -> "Avec aide → difficile"
    }

    // L'échéance annoncée est celle qui vient d'être **écrite**, et non une simulation refaite
    // ici : reconstruire un état FSRS neuf pour l'occasion promettait un ou deux jours à des
    // cartes replanifiées à trois semaines. Elle arrive avec l'écriture, d'où le temps — bref —
    // pendant lequel il n'y a encore rien à annoncer. Elle se compte en journées d'étude (voir
    // [StudyDay]), celles de la séance qui la présentera : compter des tranches de 24 h
    // tronquait, et un intervalle de deux jours, échu quelques millisecondes avant, s'annonçait
    // « demain ».
    val sessionState by viewModel.state.collectAsStateWithLifecycle()
    val days = sessionState.nextDueAt?.let {
        java.time.temporal.ChronoUnit.DAYS
            .between(StudyDay.of(java.time.Instant.now()), StudyDay.of(it))
            .coerceAtLeast(1)
    }

    val later = when {
        // Une carte ratée revient dans la séance (reprise), en révision libre aussi — deux fois
        // au plus : la reprise ratée qui épuise ce compte attend demain (voir
        // [DailySessionPlanner.requeueFailed]).
        rating == Rating.AGAIN && loaded.card.retry < DailySessionPlanner.MAX_RECOVERIES ->
            "↻ plus loin dans la séance"
        // En révision libre, annoncer une échéance serait mentir : rien n'est replanifié.
        practice -> "Entraînement : calendrier inchangé"
        rating == Rating.AGAIN -> "↻ demain"
        // Le temps que l'écriture rende l'échéance. Une ligne vide plutôt qu'un chiffre
        // provisoire : celui d'avant serait faux, et un « … » clignoterait à chaque carte.
        days == null -> ""
        days <= 1L -> "↻ demain"
        days < 30L -> "↻ dans $days jours"
        days < 60L -> "↻ dans un mois"
        else -> "↻ dans ${days / 30} mois"
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = if (missed) colors.redSoft else colors.jadeSoft
        ) {
            Column(
                Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    if (missed) "À revoir" else "✓ Juste",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Text(answerLine, style = MaterialTheme.typography.bodyLarge)
                if (why != null) {
                    Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (later.isNotEmpty()) {
                    Text(later, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // La réponse est donnée : l'entendre ne trahit plus rien.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SpeakButton(hanzi)
            Button(
                onClick = viewModel::next,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp)
            ) {
                Text("Continuer")
            }
        }
    }
}
