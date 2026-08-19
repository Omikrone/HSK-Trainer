package fr.hanzicoach.domain

import kotlin.math.hypot
import kotlin.math.max

/** Point en coordonnées normalisées : (0,0) en haut à gauche, (1,1) en bas à droite. */
data class Point(val x: Float, val y: Float)

/** Verdict rendu sur un trait, au moment où le doigt se lève. */
sealed interface StrokeVerdict {
    /** Le trait attendu a été tracé correctement. */
    data object Accepted : StrokeVerdict

    /** Le tracé ressemble à un autre trait du caractère : l'ordre est faux. */
    data class WrongOrder(val matchedStrokeIndex: Int) : StrokeVerdict

    /** La forme est bonne mais parcourue à l'envers. */
    data object WrongDirection : StrokeVerdict

    /** Le tracé ne correspond à rien de reconnaissable à cet endroit. */
    data object TooFar : StrokeVerdict
}

/**
 * Valide un trait à la fois, contre la médiane attendue.
 *
 * La V1 comparait le caractère entier une fois tout tracé : un seul trait raté invalidait
 * l'ensemble, et le message « le nombre de traits ne correspond pas » ne disait pas lequel.
 * Ici chaque trait est jugé dès qu'il est levé, ce qui permet de corriger immédiatement et rend
 * l'ordre des traits enseignable.
 *
 * Les tolérances sont proportionnelles à la longueur du trait attendu : un point isolé comme
 * celui de 主 se juge au pixel près, alors que le grand balayage de 一 supporte plusieurs pour
 * cent d'écart. Une tolérance absolue rendrait l'un impossible ou l'autre trop permissif — d'où
 * le plancher, sans lequel les traits les plus courts deviendraient intraçables.
 */
class StrokeValidator(
    /** Écart toléré aux extrémités, en fraction de la longueur du trait. */
    private val endpointFactor: Float = .34f,
    /** Écart moyen toléré le long du tracé, en fraction de la longueur du trait. */
    private val shapeFactor: Float = .22f,
    /** Plancher commun, en fraction du carré d'écriture. */
    private val floor: Float = .10f
) {

    /**
     * @param expected médianes de tous les traits du caractère, dans l'ordre officiel
     * @param index rang du trait attendu maintenant
     * @param drawn points échantillonnés du geste qui vient d'être levé
     */
    fun validate(expected: List<List<Point>>, index: Int, drawn: List<Point>): StrokeVerdict {
        val target = expected.getOrNull(index) ?: return StrokeVerdict.TooFar
        if (drawn.size < 2 || target.size < 2) return StrokeVerdict.TooFar

        if (matches(target, drawn)) return StrokeVerdict.Accepted

        // Un trait à l'envers est une erreur d'apprentissage à signaler comme telle : le sens du
        // geste fait partie de ce qu'on enseigne, au même titre que sa forme.
        if (matches(target, drawn.asReversed())) return StrokeVerdict.WrongDirection

        // Le tracé ressemble-t-il davantage à un autre trait du caractère ? Si oui, c'est une
        // erreur d'ordre — information bien plus utile qu'un « trop loin du modèle ».
        val closest = expected.indices
            .filter { it != index }
            .filter { matches(expected[it], drawn) || matches(expected[it], drawn.asReversed()) }
            .minByOrNull { shapeDistance(expected[it], drawn) }
        if (closest != null) return StrokeVerdict.WrongOrder(closest)

        return StrokeVerdict.TooFar
    }

    /** Un tracé correspond s'il part et finit au bon endroit *et* suit la bonne forme. */
    private fun matches(target: List<Point>, drawn: List<Point>): Boolean {
        val length = polylineLength(target)
        val endpointTolerance = max(floor, length * endpointFactor)
        val shapeTolerance = max(floor, length * shapeFactor)
        return endpointDistance(target, drawn) <= endpointTolerance &&
            shapeDistance(target, drawn) <= shapeTolerance
    }

    private fun endpointDistance(target: List<Point>, drawn: List<Point>): Float =
        (distance(target.first(), drawn.first()) + distance(target.last(), drawn.last())) / 2f

    /**
     * Écart de forme : distance moyenne des points tracés à la polyligne attendue, symétrisée.
     * Sans la symétrie, un geste bien trop court passerait en se blottissant sur une portion du
     * modèle — chacun de ses points serait proche, mais le modèle resterait aux trois quarts nu.
     */
    private fun shapeDistance(target: List<Point>, drawn: List<Point>): Float {
        val outward = drawn.map { pointToPolyline(it, target) }.average().toFloat()
        val inward = target.map { pointToPolyline(it, drawn) }.average().toFloat()
        return max(outward, inward)
    }

    private fun polylineLength(line: List<Point>): Float =
        line.zipWithNext().fold(0f) { total, (a, b) -> total + distance(a, b) }

    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

    private fun pointToPolyline(point: Point, line: List<Point>): Float {
        if (line.size == 1) return distance(point, line.first())
        return line.zipWithNext().minOf { (a, b) -> distanceToSegment(point, a, b) }
    }

    private fun distanceToSegment(point: Point, a: Point, b: Point): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0f) return distance(point, a)
        val t = (((point.x - a.x) * dx + (point.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        return hypot(point.x - (a.x + t * dx), point.y - (a.y + t * dy))
    }
}
