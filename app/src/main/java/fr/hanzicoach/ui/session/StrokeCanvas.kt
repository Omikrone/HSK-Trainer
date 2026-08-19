package fr.hanzicoach.ui.session

import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.PathParser
import fr.hanzicoach.domain.Point
import fr.hanzicoach.domain.StrokeValidator
import fr.hanzicoach.domain.StrokeVerdict
import kotlinx.coroutines.delay

/** Ce que le canevas montre du modèle. */
enum class GuideMode {
    /** Animation de l'ordre des traits, sans saisie : on regarde d'abord. */
    ANIMATE,

    /** Modèle en filigrane sous le doigt : on repasse dessus. */
    TRACE,

    /** Rien : on écrit de mémoire. */
    BLANK
}

/** Progression du tracé en cours, remontée à l'écran qui pilote la carte. */
data class StrokeProgress(
    val strokeIndex: Int,
    val total: Int,
    val wrongStrokes: Int,
    val hintsUsed: Int,
    val lastVerdict: StrokeVerdict? = null
) {
    val isComplete: Boolean get() = strokeIndex >= total
}

/**
 * Carré d'écriture : modèle, saisie et validation trait par trait.
 *
 * La validation se fait au lever du doigt, pas à la fin du caractère. Un trait juste se fige en
 * vert sur sa médiane de référence — s'il restait tel que tracé, l'écran accumulerait les
 * approximations de l'utilisateur et le caractère final serait illisible.
 */
@Composable
fun StrokeCanvas(
    strokesJson: String,
    mediansJson: String,
    mode: GuideMode,
    /** Affiche le point de départ du trait attendu après plusieurs échecs. */
    showHint: Boolean,
    onProgress: (StrokeProgress) -> Unit,
    modifier: Modifier = Modifier,
    validator: StrokeValidator = remember { StrokeValidator() }
) {
    val medians = remember(mediansJson) { parseMedians(mediansJson) }
    val outlines = remember(strokesJson) { parseOutlines(strokesJson) }
    val haptics = LocalHapticFeedback.current

    var completed by remember(mediansJson) { mutableIntStateOf(0) }
    var wrongStrokes by remember(mediansJson) { mutableIntStateOf(0) }
    var hintsUsed by remember(mediansJson) { mutableIntStateOf(0) }
    var verdict by remember(mediansJson) { mutableStateOf<StrokeVerdict?>(null) }
    val current = remember(mediansJson) { mutableStateListOf<Point>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Animation de l'ordre des traits : un trait apparaît toutes les 500 ms.
    var animatedStroke by remember(mediansJson, mode) { mutableIntStateOf(0) }
    LaunchedEffect(mediansJson, mode) {
        if (mode != GuideMode.ANIMATE) return@LaunchedEffect
        animatedStroke = 0
        while (animatedStroke < medians.size) {
            delay(500)
            animatedStroke++
        }
    }

    LaunchedEffect(showHint) { if (showHint) hintsUsed++ }

    val gridColor = Color(0x22000000)
    val modelColor = Color(0x33333333)
    val doneColor = Color(0xFF2E7D32)
    val inkColor = Color(0xFF1565C0)
    val hintColor = Color(0xFFEF6C00)

    val hintPulse by animateFloatAsState(
        targetValue = if (showHint) 1f else 0f,
        label = "hint"
    )

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onSizeChanged { canvasSize = it }
            .pointerInput(mediansJson, mode, completed) {
                if (mode == GuideMode.ANIMATE) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        current.clear()
                        current += offset.normalized(canvasSize)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        current += change.position.normalized(canvasSize)
                    },
                    onDragEnd = {
                        val drawn = current.toList()
                        current.clear()
                        if (completed >= medians.size) return@detectDragGestures
                        val result = validator.validate(medians, completed, drawn)
                        verdict = result
                        if (result is StrokeVerdict.Accepted) {
                            completed++
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        } else {
                            wrongStrokes++
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onProgress(StrokeProgress(completed, medians.size, wrongStrokes, hintsUsed, result))
                    },
                    onDragCancel = { current.clear() }
                )
            }
    ) {
        drawGrid(gridColor)

        val scale = size.minDimension / GLYPH_UNITS
        when (mode) {
            // On montre les traits un à un, le trait courant mis en avant.
            GuideMode.ANIMATE -> drawOutlines(outlines, scale) { index ->
                when {
                    index < animatedStroke -> modelColor
                    index == animatedStroke -> inkColor
                    else -> null
                }
            }
            // Modèle complet en filigrane, les traits déjà réussis passés au vert.
            GuideMode.TRACE -> drawOutlines(outlines, scale) { index ->
                if (index < completed) doneColor.copy(alpha = .55f) else modelColor
            }
            // De mémoire : seuls les traits validés apparaissent.
            GuideMode.BLANK -> drawOutlines(outlines, scale) { index ->
                if (index < completed) doneColor.copy(alpha = .75f) else null
            }
        }

        if (hintPulse > 0f && completed < medians.size) {
            medians[completed].firstOrNull()?.let { start ->
                drawCircle(
                    color = hintColor.copy(alpha = hintPulse),
                    radius = size.minDimension * .028f,
                    center = Offset(start.x * size.width, start.y * size.height)
                )
            }
        }

        // Le trait en cours, sous le doigt.
        val live = current.toList()
        if (live.size >= 2) {
            live.zipWithNext().forEach { (a, b) ->
                drawLine(
                    inkColor,
                    Offset(a.x * size.width, a.y * size.height),
                    Offset(b.x * size.width, b.y * size.height),
                    strokeWidth = size.minDimension * .035f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun DrawScope.drawGrid(color: Color) {
    val stroke = Stroke(width = 2f)
    drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), stroke.width)
    drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), stroke.width)
    drawLine(color, Offset.Zero, Offset(size.width, size.height), 1f)
    drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), 1f)
    drawRect(color, topLeft = Offset.Zero, size = Size(size.width, size.height), style = stroke)
}

/**
 * Les tracés de Make Me a Hanzi sont en unités 1024 avec l'axe Y vers le haut et une ligne de
 * base à 900 : d'où la translation puis l'inversion d'échelle avant de peindre.
 */
private fun DrawScope.drawOutlines(
    outlines: List<android.graphics.Path>,
    scale: Float,
    colorAt: (Int) -> Color?
) {
    drawContext.canvas.nativeCanvas.apply {
        save()
        translate(0f, BASELINE * scale)
        scale(scale, -scale)
        outlines.forEachIndexed { index, path ->
            val color = colorAt(index) ?: return@forEachIndexed
            drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                this.color = color.toArgb()
            })
        }
        restore()
    }
}

private const val GLYPH_UNITS = 1024f
private const val BASELINE = 900f

private fun Offset.normalized(size: IntSize) = Point(
    (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
    (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
)

internal fun parseMedians(json: String): List<List<Point>> =
    org.json.JSONArray(json).let { strokes ->
        (0 until strokes.length()).map { i ->
            strokes.getJSONArray(i).let { points ->
                (0 until points.length()).map { j ->
                    points.getJSONArray(j).let {
                        Point(
                            it.getDouble(0).toFloat() / GLYPH_UNITS,
                            (BASELINE - it.getDouble(1).toFloat()) / GLYPH_UNITS
                        )
                    }
                }
            }
        }
    }

internal fun parseOutlines(json: String): List<android.graphics.Path> =
    org.json.JSONArray(json).let { array ->
        (0 until array.length()).map { PathParser.createPathFromPathData(array.getString(it)) }
    }
