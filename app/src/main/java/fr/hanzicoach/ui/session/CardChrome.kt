package fr.hanzicoach.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.hanzicoach.domain.CharacterValidator
import fr.hanzicoach.domain.CharacterVerdict
import fr.hanzicoach.domain.ItemType
import fr.hanzicoach.domain.Phase
import fr.hanzicoach.domain.Rating
import fr.hanzicoach.domain.StrokeVerdict
import fr.hanzicoach.ui.LocalHanziColors

/**
 * Les deux temps d'une carte de découverte, enchaînés sans intervention : on repasse sur le
 * modèle, puis on écrit de mémoire. Un mot neuf suit le même chemin qu'un caractère neuf, case
 * après case.
 *
 * La V1 en faisait trois onglets à choisir soi-même — « Regarder », « Repasser », « Seul » —, si
 * bien qu'on pouvait valider un nouveau caractère sans jamais l'avoir écrit, et que rien
 * n'indiquait quand passer à la suite.
 */
internal enum class DiscoveryStage { TRACE, FREE }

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
internal fun FreeWriteControls(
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

/** Vérifications ratées au bout desquelles le modèle revient en filigrane. */
internal const val MODEL_AFTER_FAILED_CHECKS = 2

/** Le temps de voir le caractère se terminer avant que le canevas ne se vide. */
internal const val TRACE_HANDOVER_MILLIS = 700L

@Composable
internal fun Instruction(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    textAlign = TextAlign.Center,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable
internal fun PhaseLabel(card: fr.hanzicoach.domain.Card) {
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
 * Toute correction automatique se trompe, et pas seulement celle des tracés. La reconnaissance
 * d'écriture bute sur une main penchée ou sur un caractère découpé autrement que le modèle ; la
 * correction du pinyin ne connaît que les lectures du catalogue ; les gloses françaises de la
 * carte de reconnaissance viennent d'un dictionnaire, si bien que deux propositions disent
 * parfois la même chose ; et une phrase à trou accepte un seul mot là où la langue en accepte
 * deux. Sans porte de sortie, il ne reste qu'à s'accuser d'un « Je ne me souviens plus » qui
 * replanifie au plus tôt une carte qu'on savait. Elle est donc offerte par toutes les cartes,
 * et non par les seules cartes d'écriture.
 *
 * Discret à dessein, et jamais offert avant d'avoir fait vérifier : c'est une correction de
 * l'application, pas un raccourci pour se dispenser de répondre.
 */
@Composable
internal fun OverrideButton(onOverride: () -> Unit) =
    TextButton(onOverride) { Text("C'était juste — valider quand même") }

/** Rappel de ce que le rattrapage a fait, pour qu'une note clémente ne surprenne pas. */
@Composable
internal fun OverrideNote() = Text(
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
internal fun AcceptedNote(verdict: CharacterVerdict?) {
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
internal fun VerdictMessage(verdict: StrokeVerdict?, progress: StrokeProgress) {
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
    /** Essais où seul le ton manquait : ils comptent pour moitié (voir [Attempt.toneSlips]). */
    toneSlips: Int = 0,
    /** Les syllabes ont été trouvées : la carte ne descend pas plus bas (voir [Attempt.readingFound]). */
    readingFound: Boolean = false
) {
    val rating = remember(loaded, failedChecks, hintsUsed, revealed, toneSlips, readingFound) {
        viewModel.deducedRating(failedChecks, hintsUsed, revealed, toneSlips, readingFound)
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
        Rating.HARD -> when {
            // Renoncer sur un ton qu'on n'a pas retrouvé n'est pas tout oublier : les syllabes
            // étaient là, et elles sont la moitié de ce que la carte demande.
            readingFound && (revealed || failedChecks > 0) ->
                "Syllabes trouvées, ton manqué — la moitié du point est gardée."
            toneSlips > 0 && failedChecks == 0 && hintsUsed == 0 ->
                "Lecture juste, ton manqué — la moitié du point est gardée."
            else -> "Retrouvé, mais avec de l'aide."
        } to MaterialTheme.colorScheme.tertiary
        Rating.GOOD -> "${subject.replaceFirstChar { it.uppercase() }} est juste, du premier coup." to LocalHanziColors.current.jade
        // Plus jamais déduit : cette note ne se gagnait que par la vitesse. Le cas reste écrit
        // parce qu'une carte peut être relue depuis une sauvegarde qui en porte encore.
        Rating.EASY -> "Sans la moindre hésitation." to LocalHanziColors.current.jade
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
