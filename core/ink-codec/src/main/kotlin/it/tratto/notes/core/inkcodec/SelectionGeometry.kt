package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Stroke

/** Lasso selection and line grouping on page coordinates (pure Kotlin, used by the editor and the recognizer). */
object SelectionGeometry {

    /** Even-odd point-in-polygon test; [polygon] is x0, y0, x1, y1, ... (implicitly closed). */
    fun contains(polygon: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = polygon.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = polygon[2 * i]
            val yi = polygon[2 * i + 1]
            val xj = polygon[2 * j]
            val yj = polygon[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** A stroke is selected when at least [threshold] of its samples fall inside the lasso. */
    fun selects(polygon: FloatArray, stroke: Stroke, threshold: Float = 0.6f): Boolean {
        if (polygon.size < 6) return false
        val points = stroke.points
        var inside = 0
        for (i in 0 until points.size) if (contains(polygon, points.xs[i], points.ys[i])) inside++
        return inside >= points.size * threshold
    }

    /**
     * Groups strokes into text lines: strokes whose vertical extents overlap enough with a line join it.
     * Lines are returned top to bottom, strokes inside a line left to right.
     */
    fun groupIntoLines(strokes: List<Stroke>): List<List<Stroke>> {
        val lines = mutableListOf<MutableList<Stroke>>()
        val lineBounds = mutableListOf<Bounds>()
        for (stroke in strokes.sortedBy { it.points.bounds().minY }) {
            val b = stroke.points.bounds()
            val index = lineBounds.indexOfFirst { overlapRatio(it, b) >= 0.5f }
            if (index < 0) {
                lines += mutableListOf(stroke)
                lineBounds += b
            } else {
                lines[index] += stroke
                val l = lineBounds[index]
                lineBounds[index] = Bounds(minOf(l.minX, b.minX), minOf(l.minY, b.minY), maxOf(l.maxX, b.maxX), maxOf(l.maxY, b.maxY))
            }
        }
        return lines.indices.sortedBy { lineBounds[it].minY }.map { i -> lines[i].sortedBy { it.points.bounds().minX } }
    }

    fun boundsOf(strokes: List<Stroke>): Bounds {
        val all = strokes.map { it.points.bounds() }
        return Bounds(all.minOf { it.minX }, all.minOf { it.minY }, all.maxOf { it.maxX }, all.maxOf { it.maxY })
    }

    /** Vertical overlap relative to the shorter of the two extents (small strokes like dots join their line). */
    private fun overlapRatio(a: Bounds, b: Bounds): Float {
        val overlap = minOf(a.maxY, b.maxY) - maxOf(a.minY, b.minY)
        val shorter = minOf(a.maxY - a.minY, b.maxY - b.minY).coerceAtLeast(1f)
        return overlap / shorter
    }
}
