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
     * Marks (accents, "i" dots, "t" bars), often written later and above the letters, join the line of the
     * letter they sit on instead of starting a line of their own.
     * Lines are returned top to bottom, strokes inside a line left to right.
     */
    fun groupIntoLines(strokes: List<Stroke>): List<List<Stroke>> {
        val typical = typicalHeight(strokes)
        val (marks, letters) = strokes.partition { isMark(it.points.bounds(), typical) }
        val lines = mutableListOf<MutableList<Stroke>>()
        val lineBounds = mutableListOf<Bounds>()
        fun add(index: Int, stroke: Stroke, b: Bounds) {
            lines[index] += stroke
            val l = lineBounds[index]
            lineBounds[index] = Bounds(minOf(l.minX, b.minX), minOf(l.minY, b.minY), maxOf(l.maxX, b.maxX), maxOf(l.maxY, b.maxY))
        }
        for (stroke in letters.sortedBy { it.points.bounds().minY }) {
            val b = stroke.points.bounds()
            val index = lineBounds.indexOfFirst { overlapRatio(it, b) >= 0.5f }
            if (index < 0) {
                lines += mutableListOf(stroke)
                lineBounds += b
            } else {
                add(index, stroke, b)
            }
        }
        for (mark in marks) {
            val b = mark.points.bounds()
            val index = markLine(lineBounds, b, typical)
            if (index < 0) {
                lines += mutableListOf(mark)
                lineBounds += b
            } else {
                add(index, mark, b)
            }
        }
        return lines.indices.sortedBy { lineBounds[it].minY }.map { i -> lines[i].sortedBy { it.points.bounds().minX } }
    }

    /** A small stroke (accent, dot, bar) compared to the median stroke height. */
    fun isMark(b: Bounds, typicalHeight: Float): Boolean =
        typicalHeight > 0f && maxOf(b.maxX - b.minX, b.maxY - b.minY) < typicalHeight * MARK_SIZE

    /** Median height of [strokes]; 0 when empty. */
    fun typicalHeight(strokes: List<Stroke>): Float =
        strokes.map { it.points.bounds().let { b -> b.maxY - b.minY } }.sorted().getOrNull(strokes.size / 2) ?: 0f

    /** The line a mark belongs to: horizontally over it, vertically on it or just above/below; -1 if none. */
    private fun markLine(lineBounds: List<Bounds>, b: Bounds, typical: Float): Int {
        val cx = (b.minX + b.maxX) / 2
        val cy = (b.minY + b.maxY) / 2
        return lineBounds.indices
            .filter { i -> lineBounds[i].let { cx >= it.minX - typical && cx <= it.maxX + typical } }
            .map { i -> i to lineBounds[i].let { l -> if (cy < l.minY) l.minY - cy else if (cy > l.maxY) cy - l.maxY else 0f } }
            .filter { (_, distance) -> distance <= typical * MARK_REACH }
            .minByOrNull { it.second }?.first ?: -1
    }

    private const val MARK_SIZE = 0.45f
    private const val MARK_REACH = 1.2f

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

    /**
     * A circle gesture: a stroke that ends near where it started after going around (path much longer than the
     * gap), big enough to hold a word. Returns it as a polygon (x0, y0, x1, y1, ...) or null.
     */
    fun loop(points: it.tratto.notes.core.model.StrokePoints): FloatArray? {
        if (points.size < MIN_LOOP_POINTS) return null
        val b = points.bounds()
        val (w, h) = (b.maxX - b.minX) to (b.maxY - b.minY)
        if (w < MIN_LOOP_SIZE || h < MIN_LOOP_SIZE) return null
        val gap = kotlin.math.hypot(points.xs.last() - points.xs.first(), points.ys.last() - points.ys.first())
        var path = 0f
        for (i in 1 until points.size) path += kotlin.math.hypot(points.xs[i] - points.xs[i - 1], points.ys[i] - points.ys[i - 1])
        if (gap > maxOf(w, h) * MAX_LOOP_GAP || path < 2 * (w + h) * MIN_LOOP_PATH) return null
        return FloatArray(points.size * 2) { i -> if (i % 2 == 0) points.xs[i / 2] else points.ys[i / 2] }
    }

    private const val MIN_LOOP_POINTS = 8
    private const val MIN_LOOP_SIZE = 12f
    private const val MAX_LOOP_GAP = 0.35f
    /** Share of its bounding box's perimeter the path covers: ~0.8 around an ellipse, ~0.4 for a "C". */
    private const val MIN_LOOP_PATH = 0.65f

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
