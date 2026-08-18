package fr.hanzicoach.domain

import kotlin.math.hypot

data class Point(val x: Float, val y: Float)
data class StrokeResult(val accepted: Boolean, val error: Error? = null) { enum class Error { COUNT, ORDER, DIRECTION, GEOMETRY } }

class StrokeMatcher(private val tolerance: Float = .16f) {
    fun validate(expected: List<List<Point>>, drawn: List<List<Point>>): StrokeResult {
        if (expected.size != drawn.size) return StrokeResult(false, StrokeResult.Error.COUNT)
        expected.indices.forEach { index ->
            val e = expected[index]; val d = drawn[index]
            if (e.isEmpty() || d.isEmpty()) return StrokeResult(false, StrokeResult.Error.GEOMETRY)
            val forward = distance(e.first(), d.first()) + distance(e.last(), d.last())
            val reverse = distance(e.first(), d.last()) + distance(e.last(), d.first())
            if (reverse + tolerance < forward) return StrokeResult(false, StrokeResult.Error.DIRECTION)
            if (forward / 2 > tolerance) {
                val other = expected.indices.filter { it != index }.minOfOrNull { candidate ->
                    distance(expected[candidate].first(), d.first()) + distance(expected[candidate].last(), d.last())
                }
                return StrokeResult(false, if (other != null && other < forward) StrokeResult.Error.ORDER else StrokeResult.Error.GEOMETRY)
            }
        }
        return StrokeResult(true)
    }
    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
}
