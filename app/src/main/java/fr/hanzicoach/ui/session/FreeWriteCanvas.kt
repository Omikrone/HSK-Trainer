package fr.hanzicoach.ui.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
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
            // Un point comme celui de 主 se pose d'une tape, sans jamais glisser : sans ce
            // détecteur, ce trait-là serait impossible à écrire.
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset -> state.strokes += listOf(offset.normalized(canvasSize)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        state.current.clear()
                        state.current += offset.normalized(canvasSize)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        state.current += change.position.normalized(canvasSize)
                    },
                    onDragEnd = {
                        state.strokes += state.current.toList()
                        state.current.clear()
                    },
                    onDragCancel = { state.current.clear() }
                )
            }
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
