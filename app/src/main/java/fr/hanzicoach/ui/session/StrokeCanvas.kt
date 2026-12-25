package fr.hanzicoach.ui.session

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.hypot

/** Ce que le canevas montre du modèle. */
enum class GuideMode {
    /** Animation de l'ordre des traits, sans saisie : on regarde d'abord. */
    ANIMATE,

    /** Modèle en filigrane sous le doigt : on repasse dessus. */
    TRACE
}

/**
 * Progression du tracé guidé, remontée à l'écran qui pilote la carte.
 *
 * Rien ici ne sert à noter la carte : le tracé guidé est le temps de l'apprentissage, et les
 * hésitations qu'on y fait n'ont pas à peser sur la révision. La note vient de ce qui suit,
 * quand le caractère est écrit de mémoire.
 */
data class StrokeProgress(
    val strokeIndex: Int,
    val total: Int,
    val lastVerdict: StrokeVerdict? = null
) : java.io.Serializable {
    val isComplete: Boolean get() = strokeIndex >= total
}

/** Un trait qui vient d'être validé et glisse de son tracé vers sa position de référence. */
private data class SettlingStroke(val index: Int, val from: List<Point>, val to: List<Point>)

/**
 * Carré d'écriture guidé : modèle, saisie et validation trait par trait.
 *
 * C'est le canevas de l'apprentissage, celui où l'on suit le modèle. Écrire de mémoire se fait
 * sur [FreeWriteCanvas], qui n'interrompt pas le geste.
 *
 * La validation se fait au lever du doigt, pas à la fin du caractère. Un trait juste ne reste
 * pas tel qu'il a été tracé — sinon l'écran accumulerait les approximations de l'utilisateur et
 * le caractère final serait illisible : il se **recale** sur sa médiane de référence par une
 * courte animation, puis laisse place au trait du modèle. Le geste reste ainsi lisible comme le
 * sien, et le résultat comme le caractère.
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
    /**
     * Tout changement de cette valeur efface le tracé et remet les compteurs à zéro. C'est ce
     * qui permet d'enchaîner deux essais sur le même caractère — repasser sur le modèle, puis
     * l'écrire de mémoire — sans que le second hérite du premier. Le mode ne peut pas jouer ce
     * rôle : il change aussi quand un indice apparaît, en plein milieu d'un essai.
     */
    attemptKey: Any = Unit,
    /**
     * Couleur du caractère une fois repassé en entier, à la place de l'encre : la réussite se
     * voit sur le caractère lui-même. Nulle, il garde la couleur de l'encre.
     */
    doneColor: Color? = null,
    validator: StrokeValidator = remember { StrokeValidator() }
) {
    val medians = remember(mediansJson) { parseMedians(mediansJson) }
    val outlines = remember(strokesJson) { parseOutlines(strokesJson) }
    val haptics = LocalHapticFeedback.current

    // Gardés à la rotation, comme l'avancement que la carte en tient : sans quoi la carte se
    // croyait à son troisième trait sur un canevas revenu au premier.
    var completed by rememberSaveable(mediansJson, attemptKey) { mutableIntStateOf(0) }
    var verdict by rememberSaveable(mediansJson, attemptKey) { mutableStateOf<StrokeVerdict?>(null) }
    var settling by remember(mediansJson, attemptKey) { mutableStateOf<SettlingStroke?>(null) }
    val current = remember(mediansJson, attemptKey) { mutableStateListOf<Point>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val settle = remember { Animatable(1f) }
    LaunchedEffect(settling) {
        if (settling == null) return@LaunchedEffect
        settle.snapTo(0f)
        settle.animateTo(1f, tween(SETTLE_MILLIS, easing = FastOutSlowInEasing))
        settling = null
    }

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

    // L'écran pilote la carte à partir de la progression : il faut donc qu'il apprenne le
    // retour à zéro, sinon un caractère déjà complet le resterait au début de l'essai suivant.
    // Le compte restauré, pas zéro : après une rotation, la carte repassait à « Trait 1 sur 3 »
    // sur un canevas qui en avait gardé un d'encré. Un nouvel essai, lui, repart bien de zéro.
    LaunchedEffect(mediansJson, attemptKey) { onProgress(StrokeProgress(completed, medians.size)) }

    val (gridColor, modelColor, inkColor, hintColor) = inkPalette()

    val hintPulse by animateFloatAsState(
        targetValue = if (showHint) 1f else 0f,
        label = "hint"
    )

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onSizeChanged { canvasSize = it }
            .inkGestures(
                mediansJson, attemptKey, mode, completed,
                enabled = mode != GuideMode.ANIMATE,
                onStart = { offset ->
                    current.clear()
                    current += offset.normalized(canvasSize)
                },
                onMove = { offset -> current += offset.normalized(canvasSize) },
                onEnd = {
                    val drawn = current.toList()
                    current.clear()
                    // Une tape sans glissement ne dit rien d'un trait : la juger renverrait un
                    // « trop loin » sur un simple effleurement.
                    if (drawn.size >= 2 && completed < medians.size) {
                        val result = validator.validate(medians, completed, drawn)
                        verdict = result
                        if (result is StrokeVerdict.Accepted) {
                            settling = SettlingStroke(
                                index = completed,
                                from = resample(drawn, SETTLE_POINTS),
                                to = resample(medians[completed], SETTLE_POINTS)
                            )
                            completed++
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        onProgress(StrokeProgress(completed, medians.size, result))
                    }
                },
            )
    ) {
        drawGrid(gridColor)

        val scale = size.minDimension / GLYPH_UNITS
        val moving = settling
        val settled = settle.value
        // Le trait en cours de recalage apparaît en fondu : le tracé de l'utilisateur s'efface
        // à mesure que celui du modèle se dessine, sans à-coup entre les deux.
        val settlingAlpha = { index: Int -> if (index == moving?.index) inkColor.copy(alpha = settled) else null }

        when (mode) {
            // On montre les traits un à un, le trait courant mis en avant.
            GuideMode.ANIMATE -> drawOutlines(outlines, scale) { index ->
                when {
                    index < animatedStroke -> modelColor
                    index == animatedStroke -> inkColor
                    else -> null
                }
            }
            // Modèle complet en filigrane, les traits déjà réussis passés à l'encre.
            GuideMode.TRACE -> {
                val done = doneColor?.takeIf { medians.isNotEmpty() && completed >= medians.size }
                drawOutlines(outlines, scale) { index ->
                    settlingAlpha(index) ?: if (index < completed) done ?: inkColor else modelColor
                }
            }
        }

        if (moving != null) {
            drawInk(
                points = moving.from.indices.map { lerp(moving.from[it], moving.to[it], settled) },
                color = inkColor.copy(alpha = 1f - settled),
                width = size.minDimension * (LIVE_WIDTH + (SETTLED_WIDTH - LIVE_WIDTH) * settled)
            )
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
        drawInk(current.toList(), inkColor, size.minDimension * LIVE_WIDTH)
    }
}

/** Durée du recalage : assez pour être vu, trop court pour qu'on l'attende. */
private const val SETTLE_MILLIS = 220

/** Nombre de points sur lesquels le recalage est interpolé, quelle que soit la longueur du geste. */
private const val SETTLE_POINTS = 40

/**
 * Épaisseur du trait sous le doigt, en fraction du côté du carré.
 *
 * Volontairement plus fine que celle du modèle : l'encre de l'utilisateur doit se lire comme une
 * écriture, pas comme un pinceau. Un trait épais empâte les caractères denses — les cinq traits
 * de 車 se touchent — et masque sous lui le point d'appui du doigt, ce qui fait croire à un
 * décalage du tracé.
 */
internal const val LIVE_WIDTH = .022f

/** Épaisseur du trait recalé, au moment où il rejoint le modèle et prend son épaisseur. */
internal const val SETTLED_WIDTH = .055f

/**
 * Saisie d'encre : le trait part exactement d'où le doigt se pose.
 *
 * `detectDragGestures` ne convient pas à un carré d'écriture. Il n'annonce le geste qu'une fois
 * le seuil de déplacement (« touch slop ») franchi et donne alors la position *après* ce seuil :
 * le début du trait est purement et simplement perdu, et l'encre démarre à quelques millimètres
 * du doigt, dans la direction du geste. Sur une page qui défile l'écart passe inaperçu ; ici il
 * se voit, et il fausse la validation, qui juge d'abord le point de départ du trait.
 *
 * On part donc de `awaitFirstDown`, sans seuil : le premier point est celui du contact, et le
 * geste est capté dès le premier déplacement — ce qui empêche du même coup la page de défiler
 * sous le doigt pendant qu'on écrit.
 *
 * Une tape sans glissement produit un trait d'un seul point : c'est ce que doit être un point
 * comme celui de 主, et chaque canevas décide de ce qu'il en fait.
 */
internal fun Modifier.inkGestures(
    vararg keys: Any?,
    enabled: Boolean = true,
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit
) = pointerInput(keys = arrayOf(*keys, enabled)) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        onStart(down.position)
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            // Doigt levé, ou geste repris par quelqu'un d'autre : dans les deux cas le trait
            // s'arrête ici, et il est conservé. La boucle de `drag` de Compose distingue au
            // contraire une fin normale d'une annulation, ce qui obligeait l'appelant à choisir
            // entre garder et jeter le trait — et jeter de l'encre déjà vue à l'écran est la
            // seule chose qu'un carré d'écriture ne doit jamais faire.
            if (change == null || !change.pressed) {
                change?.consume()
                break
            }
            // Android groupe plusieurs échantillons dans un même événement. Les positions
            // intermédiaires sont ce qui distingue une courbe d'une suite de segments dès que
            // le geste est rapide : les ignorer coupe les angles du tracé.
            change.historical.forEach { onMove(it.position) }
            onMove(change.position)
            change.consume()
        }
        onEnd()
    }
}

/**
 * Une polyligne d'encre, lissée. Les points bruts du doigt reliés par des segments donnent un
 * trait anguleux à chaque échantillon ; en passant par les milieux avec une courbe quadratique,
 * le tracé suit la main et tient en un seul chemin à dessiner.
 */
internal fun DrawScope.drawInk(points: List<Point>, color: Color, width: Float) {
    if (points.isEmpty()) return
    val first = points.first().toOffset(size)
    if (points.size == 1) {
        drawCircle(color, width / 2f, first)
        return
    }
    val path = Path()
    path.moveTo(first.x, first.y)
    var previous = first
    for (index in 1 until points.size) {
        val point = points[index].toOffset(size)
        val middle = Offset((previous.x + point.x) / 2f, (previous.y + point.y) / 2f)
        path.quadraticTo(previous.x, previous.y, middle.x, middle.y)
        previous = point
    }
    path.lineTo(previous.x, previous.y)
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.drawGrid(color: Color) {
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
internal fun DrawScope.drawOutlines(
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

internal const val GLYPH_UNITS = 1024f
internal const val BASELINE = 900f

internal fun Offset.normalized(size: IntSize) = Point(
    (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
    (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
)

internal fun Point.toOffset(size: Size) = Offset(x * size.width, y * size.height)

private fun lerp(from: Point, to: Point, ratio: Float) =
    Point(from.x + (to.x - from.x) * ratio, from.y + (to.y - from.y) * ratio)

/**
 * Rééchantillonne une polyligne à [count] points équidistants le long de son parcours.
 *
 * Le geste de l'utilisateur et la médiane de référence n'ont ni le même nombre de points ni le
 * même espacement ; les ramener à une base commune est ce qui permet d'interpoler l'un vers
 * l'autre point à point pendant le recalage.
 */
private fun resample(line: List<Point>, count: Int): List<Point> {
    if (line.isEmpty() || count <= 0) return emptyList()
    if (line.size == 1 || count == 1) return List(count) { line.first() }
    val distances = FloatArray(line.size)
    for (index in 1 until line.size) {
        distances[index] = distances[index - 1] +
            hypot(line[index].x - line[index - 1].x, line[index].y - line[index - 1].y)
    }
    val total = distances.last()
    if (total <= 0f) return List(count) { line.first() }
    var segment = 1
    return List(count) { step ->
        val target = total * step / (count - 1)
        while (segment < line.size - 1 && distances[segment] < target) segment++
        val start = distances[segment - 1]
        val end = distances[segment]
        val ratio = if (end > start) (target - start) / (end - start) else 0f
        lerp(line[segment - 1], line[segment], ratio)
    }
}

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
