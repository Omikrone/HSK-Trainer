package fr.hanzicoach.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import fr.hanzicoach.domain.Point

/**
 * Le caractère écrit de mémoire, d'un bout à l'autre.
 *
 * Les traits sont conservés tels quels et rien n'est jugé pendant l'écriture : c'est tout
 * l'intérêt du mode. Le tracé guidé validait au lever de chaque doigt, ce qui convient pour
 * apprendre l'ordre des traits mais hache le geste dès qu'on écrit vraiment — un trait refusé
 * bloquait le caractère tant qu'il n'était pas repris à l'endroit exact attendu. Ici on écrit,
 * puis on fait vérifier ; c'est l'écran qui décide quand, avec [fr.hanzicoach.domain.CharacterValidator].
 */
@Stable
class FreeWriteState {
    /** Traits terminés, dans l'ordre où ils ont été tracés. */
    val strokes = mutableStateListOf<List<Point>>()

    /** Le trait sous le doigt, encore en cours. */
    internal val current = mutableStateListOf<Point>()

    val isEmpty: Boolean get() = strokes.isEmpty()

    /** Le doigt vient de se poser : un nouveau trait commence à ce point. */
    internal fun begin(point: Point) {
        current.clear()
        current += point
    }

    internal fun extend(point: Point) {
        current += point
    }

    /**
     * Le doigt s'est levé : le trait en cours rejoint les autres.
     *
     * Un trait vide n'est jamais conservé. Le validateur les écarte de son côté, si bien qu'un
     * seul trait vide suffirait à faire diverger le compte annoncé à l'utilisateur — « vous avez
     * tracé six traits » — de celui sur lequel le caractère est jugé.
     */
    internal fun commit() {
        if (current.isNotEmpty()) strokes += current.toList()
        current.clear()
    }

    /** Efface le dernier trait : la correction naturelle quand on s'est trompé d'un geste. */
    fun undo() {
        if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex)
    }

    fun clear() {
        strokes.clear()
        current.clear()
    }
}

/** Un état d'écriture par essai : tout changement des [keys] repart d'un carré vide. */
@Composable
fun rememberFreeWriteState(vararg keys: Any?): FreeWriteState = remember(*keys) { FreeWriteState() }

@Composable
fun FreeWriteCanvas(
    state: FreeWriteState,
    strokesJson: String,
    /** Modèle en filigrane sous le tracé : seulement une fois qu'il a été donné ou révélé. */
    showModel: Boolean,
    /** À faux, le carré ne prend plus de traits : la carte est corrigée, on la relit. */
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val outlines = remember(strokesJson) { parseOutlines(strokesJson) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val gridColor = Color(0x22000000)
    val modelColor = Color(0x33333333)
    val inkColor = Color(0xFF141414)

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onSizeChanged { canvasSize = it }
            // Un seul détecteur pour le glissement comme pour la tape : un point comme celui de
            // 主 se pose sans jamais glisser, et sort d'ici comme un trait d'un seul point.
            //
            // `state` est une clé : chaque essai a le sien, et le détecteur doit repartir avec.
            // Sans cela il continuerait d'écrire dans l'état de l'essai précédent — le canevas
            // resterait vierge sous le doigt, ce qui arrivait déjà d'une case à l'autre d'un mot.
            .inkGestures(
                state,
                enabled = enabled,
                onStart = { offset -> state.begin(offset.normalized(canvasSize)) },
                onMove = { offset -> state.extend(offset.normalized(canvasSize)) },
                onEnd = { state.commit() }
            )
    ) {
        drawGrid(gridColor)

        if (showModel) {
            drawOutlines(outlines, size.minDimension / GLYPH_UNITS) { modelColor }
        }

        // Le tracé de l'utilisateur reste tel qu'il l'a écrit : c'est lui qu'il compare au modèle.
        val width = size.minDimension * LIVE_WIDTH
        state.strokes.forEach { drawInk(it, inkColor, width) }
        drawInk(state.current.toList(), inkColor, width)
    }
}
