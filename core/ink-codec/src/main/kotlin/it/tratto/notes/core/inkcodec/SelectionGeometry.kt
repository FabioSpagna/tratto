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

    /**
     * A strike-through gesture: an almost straight, almost horizontal line, long enough to be deliberate.
     * Returns its horizontal extent and height (minX, maxX, y) or null.
     */
    fun strikeLine(points: it.tratto.notes.core.model.StrokePoints): Triple<Float, Float, Float>? {
        if (points.size < 2) return null
        val dx = points.xs.last() - points.xs.first()
        val dy = points.ys.last() - points.ys.first()
        val chord = kotlin.math.hypot(dx, dy)
        if (chord < MIN_STRIKE_LENGTH) return null
        var path = 0f
        for (i in 1 until points.size) path += kotlin.math.hypot(points.xs[i] - points.xs[i - 1], points.ys[i] - points.ys[i - 1])
        val straight = chord / path >= MIN_STRAIGHTNESS
        val horizontal = kotlin.math.abs(dy) <= kotlin.math.abs(dx) * MAX_SLOPE
        if (!straight || !horizontal) return null
        val b = points.bounds()
        return Triple(b.minX, b.maxX, (b.minY + b.maxY) / 2)
    }

    /**
     * True when the strike line crosses [target] through its middle band (not under it, so underlines survive)
     * and covers most of its width.
     */
    fun strikes(line: Triple<Float, Float, Float>, target: Bounds): Boolean {
        val (minX, maxX, y) = line
        val height = target.maxY - target.minY
        val inMiddle = y >= target.minY + height * BAND && y <= target.maxY - height * BAND
        val width = (target.maxX - target.minX).coerceAtLeast(1f)
        val covered = (minOf(maxX, target.maxX) - maxOf(minX, target.minX)) / width
        return inMiddle && covered >= MIN_COVERAGE
    }

    private const val MIN_STRIKE_LENGTH = 40f
    private const val MIN_STRAIGHTNESS = 0.92f
    private const val MAX_SLOPE = 0.2f
    private const val BAND = 0.2f
    private const val MIN_COVERAGE = 0.6f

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
