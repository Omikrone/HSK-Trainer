package fr.hanzicoach.domain

import kotlin.math.hypot

/**
 * Géométrie des polylignes, partagée par les deux validateurs.
 *
 * Le tracé guidé compare un trait à sa médiane, le tracé libre compare un caractère entier à
 * l'ensemble de ses médianes : dans les deux cas, la question est la distance entre deux
 * polylignes exprimées en coordonnées normalisées du carré d'écriture.
 */

internal fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

internal fun polylineLength(line: List<Point>): Float =
    line.zipWithNext().fold(0f) { total, (a, b) -> total + distance(a, b) }

/** Écart aux extrémités : c'est lui, et lui seul, qui porte le sens du geste. */
internal fun endpointDistance(target: List<Point>, drawn: List<Point>): Float =
    (distance(target.first(), drawn.first()) + distance(target.last(), drawn.last())) / 2f

/**
 * Écart de forme : distance moyenne des points tracés à la polyligne attendue, symétrisée.
 * Sans la symétrie, un geste bien trop court passerait en se blottissant sur une portion du
 * modèle — chacun de ses points serait proche, mais le modèle resterait aux trois quarts nu.
 */
internal fun shapeDistance(target: List<Point>, drawn: List<Point>): Float {
    if (target.isEmpty() || drawn.isEmpty()) return Float.MAX_VALUE
    val outward = drawn.map { pointToPolyline(it, target) }.average().toFloat()
    val inward = target.map { pointToPolyline(it, drawn) }.average().toFloat()
    return maxOf(outward, inward)
}

/**
 * Le geste couvre-t-il assez du trait attendu ?
 *
 * La symétrie de [shapeDistance] ne suffit pas : la moyenne se calcule sur les sommets de la
 * médiane, répartis inégalement, et un trait de 一 coupé à la moitié restait sous la tolérance.
 * Un trait court — un point, un crochet — en est dispensé : son tracé se juge sur la forme, et
 * un doigt qui le dépasse ou s'arrête un peu avant ne dit rien de la mémoire.
 */
internal fun coversLength(target: List<Point>, drawn: List<Point>, floor: Float): Boolean {
    val expected = polylineLength(target)
    return expected <= floor || polylineLength(drawn) >= expected * MIN_LENGTH_RATIO
}

/** Part du trait attendu qu'un geste doit au moins parcourir. */
private const val MIN_LENGTH_RATIO = .6f

internal fun pointToPolyline(point: Point, line: List<Point>): Float {
    if (line.size == 1) return distance(point, line.first())
    return line.zipWithNext().minOf { (a, b) -> distanceToSegment(point, a, b) }
}

internal fun distanceToSegment(point: Point, a: Point, b: Point): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lengthSquared = dx * dx + dy * dy
    if (lengthSquared == 0f) return distance(point, a)
    val t = (((point.x - a.x) * dx + (point.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
    return hypot(point.x - (a.x + t * dx), point.y - (a.y + t * dy))
}
