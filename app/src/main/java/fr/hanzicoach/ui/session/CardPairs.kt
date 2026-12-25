package fr.hanzicoach.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.hanzicoach.ui.LocalHanziColors
import kotlinx.coroutines.delay

/**
 * Une carte « Paires » : l'objet révisé et trois voisins à gauche, leurs sens mêlés à droite, à
 * relier (maquette).
 *
 * On touche une case, puis une case de l'autre colonne. Une autre case de la même colonne déplace
 * le choix ; retoucher la case choisie l'annule. Un lien juste passe en vert et se fige ; un lien
 * faux clignote en rouge le temps d'être vu, puis s'efface, et l'on recommence — sans limite
 * d'essais. Le panneau de correction ne paraît qu'une fois tout relié : la réussite reste sous les
 * yeux, les quatre paires en vert, et rien n'avance sans « Continuer ».
 *
 * Seul l'objet dû est noté, et comme une carte « Sens » : par les erreurs qui le touchent — un
 * sens faux tenté sur lui, ou son sens tenté sur un voisin. Aucune : juste (facile si c'est
 * rapide) ; une ou deux : difficile ; trois : à revoir, et repris plus loin en « Sens » à deux
 * choix. Une erreur entre deux voisins clignote comme les autres mais ne compte pas : ces voisins
 * n'ont pas d'échéance ici, et elle ne dit rien de l'objet dû. La maquette faisait échouer la
 * carte au premier lien faux ; les autres cartes de choix notent au nombre d'erreurs, celle-ci
 * aussi.
 *
 * Ni « Je ne sais pas » ni réponse donnée : les essais sont illimités, et la carte se finit
 * toujours en reliant. « C'était juste » — les gloses viennent d'un dictionnaire, deux peuvent se
 * recouper — remet les erreurs à zéro et laisse finir de relier.
 *
 * Limite connue : relié en dernier, l'objet dû se trouve par élimination. La carte reste un
 * rappel, sur un objet déjà solide — c'est ce qui la fait poser en paires —, et une erreur faite
 * avant le dernier lien compte toujours.
 */
@Composable
internal fun PairsCardContent(loaded: PairsCard, index: Int, mode: SessionMode, viewModel: SessionViewModel) {
    val key = "${index}:${loaded.card.itemId}:${loaded.card.phase}"
    // Les objets reliés, par leur case de gauche : leurs sens s'en déduisent.
    var linked by rememberSaveable(key) { mutableStateOf(emptySet<String>()) }
    // Les erreurs qui touchent l'objet dû : ce qui note la carte.
    var missed by rememberSaveable(key) { mutableIntStateOf(0) }
    var pickedItem by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var pickedSense by rememberSaveable(key) { mutableStateOf<String?>(null) }
    // Le lien refusé qui clignote. Une rotation l'efface, ce qui ne fait qu'abréger l'éclair.
    var refused by remember(key) { mutableStateOf<Pair<String, String>?>(null) }
    val done = linked.size == loaded.links
    val linkedSenses = linked.map { loaded.pairs.getValue(it) }.toSet()

    LaunchedEffect(refused) {
        if (refused != null) {
            delay(REFUSED_MILLIS)
            refused = null
        }
    }

    fun link(item: String, sense: String) {
        pickedItem = null
        pickedSense = null
        if (loaded.pairs[item] == sense) linked = linked + item
        else {
            refused = item to sense
            if (item == loaded.glyph || sense == loaded.answer) missed++
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PhaseLabel(loaded.card, pairs = true)
        if (!done) CardTitle("Relie")
        // Les caractères à la taille de la maquette tant qu'ils tiennent dans une demi-largeur ;
        // des mots de trois ou quatre caractères passent un cran en dessous.
        val glyphSize = if (loaded.items.all { it.length <= 2 }) 30.sp else 24.sp
        val glyphStyle = TextStyle(fontSize = glyphSize, lineHeight = glyphSize * 1.25f)
        loaded.items.indices.forEach { row ->
            val item = loaded.items[row]
            val sense = loaded.senses[row]
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PairCell(
                    text = item,
                    style = glyphStyle,
                    matched = item in linked,
                    picked = pickedItem == item,
                    flashing = refused?.first == item,
                    modifier = Modifier.weight(1f)
                ) {
                    if (refused == null) {
                        val chosenSense = pickedSense
                        when {
                            chosenSense != null -> link(item, chosenSense)
                            pickedItem == item -> pickedItem = null
                            else -> pickedItem = item
                        }
                    }
                }
                PairCell(
                    text = sense,
                    style = MaterialTheme.typography.bodyLarge,
                    matched = sense in linkedSenses,
                    picked = pickedSense == sense,
                    flashing = refused?.second == sense,
                    modifier = Modifier.weight(1f)
                ) {
                    if (refused == null) {
                        val chosenItem = pickedItem
                        when {
                            chosenItem != null -> link(chosenItem, sense)
                            pickedSense == sense -> pickedSense = null
                            else -> pickedSense = sense
                        }
                    }
                }
            }
        }
        if (done) {
            Conclusion(
                loaded = loaded,
                index = index,
                viewModel = viewModel,
                practice = mode.isPractice,
                failedChecks = missed,
                hintsUsed = 0,
                revealed = false
            )
        } else if (missed > 0) {
            // Jusqu'au dernier lien seulement : le panneau de correction, une fois paru, a déjà
            // enregistré la carte.
            OverrideButton { missed = 0 }
        }
    }
}

/**
 * Une case de la carte « Paires ». Le bord dit l'état : fin et gris au repos, épais et encré une
 * fois choisie, rouge le temps d'un refus, vert une fois reliée — la case est alors figée.
 */
@Composable
private fun PairCell(
    text: String,
    style: TextStyle,
    matched: Boolean,
    picked: Boolean,
    flashing: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = LocalHanziColors.current
    val ink = MaterialTheme.colorScheme.onSurface
    val border = when {
        matched -> BorderStroke(1.5.dp, colors.jade)
        flashing -> BorderStroke(1.5.dp, colors.red)
        picked -> BorderStroke(2.dp, ink)
        else -> BorderStroke(1.dp, colors.line)
    }
    OutlinedButton(
        onClick = onClick,
        enabled = !matched,
        modifier = modifier.fillMaxHeight().heightIn(min = 56.dp).semantics { selected = picked },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (flashing) colors.redSoft else Color.Transparent,
            contentColor = if (flashing) colors.red else ink,
            disabledContainerColor = colors.jadeSoft,
            disabledContentColor = colors.jade
        ),
        border = border,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(text, style = style, textAlign = TextAlign.Center)
    }
}

/** Durée de l'éclair rouge d'un lien refusé, en millisecondes (maquette : 650). */
private const val REFUSED_MILLIS = 650L
