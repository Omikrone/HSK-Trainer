package fr.hanzicoach.domain

import kotlin.math.hypot

data class Point(val x: Float, val y: Float)
data class StrokeResult(val accepted: Boolean, val error: Error? = null) { enum class Error { COUNT, ORDER, DIRECTION, GEOMETRY } }

class StrokeMatcher(private val tolerance: Float = .18f) {
    fun validate(expected: List<List<Point>>, drawn: List<List<Point>>): StrokeResult {
        if (expected.size != drawn.size) return StrokeResult(false, StrokeResult.Error.COUNT)
        expected.indices.forEach { index ->
            val e = expected[index]; val d = drawn[index]
            if (e.isEmpty() || d.isEmpty()) return StrokeResult(false, StrokeResult.Error.GEOMETRY)
            val forward = distance(e.first(), d.first()) + distance(e.last(), d.last())
            val reverse = distance(e.first(), d.last()) + distance(e.last(), d.first())
            if (reverse + tolerance < forward) return StrokeResult(false, StrokeResult.Error.DIRECTION)
            val proximity = d.map { point -> polylineDistance(point, e) }.average().toFloat()
            if (forward / 2 > tolerance * 1.75f || proximity > tolerance) {
                val other = expected.indices.filter { it != index }.minOfOrNull { candidate ->
                    d.map { point -> polylineDistance(point, expected[candidate]) }.average()
                }
                return StrokeResult(false, if (other != null && other < proximity) StrokeResult.Error.ORDER else StrokeResult.Error.GEOMETRY)
            }
        }
        return StrokeResult(true)
    }
    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
    private fun polylineDistance(point: Point, line: List<Point>): Float = line.zipWithNext().minOfOrNull { (a, b) ->
        val dx = b.x - a.x; val dy = b.y - a.y; val length2 = dx * dx + dy * dy
        val t = if (length2 == 0f) 0f else (((point.x - a.x) * dx + (point.y - a.y) * dy) / length2).coerceIn(0f, 1f)
        hypot(point.x - (a.x + t * dx), point.y - (a.y + t * dy))
    } ?: distance(point, line.first())
}
