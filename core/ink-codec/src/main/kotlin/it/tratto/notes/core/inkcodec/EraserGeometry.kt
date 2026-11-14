package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import kotlin.math.sqrt

/**
 * Eraser hit testing and splitting on stroke samples (page units). The eraser is a circle of radius
 * [EraserCircle.radius]; a stroke is touched when the circle reaches its centre line inflated by the brush radius.
 */
data class EraserCircle(val x: Float, val y: Float, val radius: Float)

object EraserGeometry {

    /** Whole-stroke eraser: true if the circle touches the stroke drawn with [strokeRadius]. */
    fun touches(points: StrokePoints, strokeRadius: Float, eraser: EraserCircle): Boolean {
        val reach = eraser.radius + strokeRadius
        val reach2 = reach * reach
        if (points.size == 1) return dist2(points.xs[0], points.ys[0], eraser.x, eraser.y) <= reach2
        for (i in 0 until points.size - 1) {
            if (segmentDist2(eraser.x, eraser.y, points.xs[i], points.ys[i], points.xs[i + 1], points.ys[i + 1]) <= reach2) {
                return true
            }
        }
        return false
    }

    /**
     * Partial eraser: removes the part of the centre line inside the circle (inflated by [strokeRadius]) and
     * returns the remaining pieces, cut exactly at the circle boundary with interpolated pressure/tilt/time.
     * Returns null when the stroke is not touched. Pieces shorter than two samples are dropped.
     */
    fun cut(points: StrokePoints, strokeRadius: Float, eraser: EraserCircle): List<StrokePoints>? {
        if (!touches(points, strokeRadius, eraser)) return null
        if (points.size == 1) return emptyList()
        val circle = EraserCircle(eraser.x, eraser.y, eraser.radius + strokeRadius)
        val pieces = mutableListOf<StrokePoints>()
        var current = if (isOutside(points, 0, circle)) PieceBuilder(points).also { it.addSample(0) } else null

        for (i in 0 until points.size - 1) {
            for (t in boundaryCrossings(points, i, circle)) {
                if (current != null) {
                    current.addInterpolated(i, t)
                    current.build()?.let(pieces::add)
                    current = null
                } else {
                    current = PieceBuilder(points).also { it.addInterpolated(i, t) }
                }
            }
            if (current != null) current.addSample(i + 1)
        }
        current?.build()?.let(pieces::add)
        return pieces
    }

    private fun isOutside(points: StrokePoints, i: Int, c: EraserCircle) =
        dist2(points.xs[i], points.ys[i], c.x, c.y) > c.radius * c.radius

    /** Parameters t in (0, 1) where segment i → i+1 crosses the circle boundary, in order. */
    private fun boundaryCrossings(points: StrokePoints, i: Int, c: EraserCircle): List<Float> {
        val ax = points.xs[i] - c.x
        val ay = points.ys[i] - c.y
        val dx = points.xs[i + 1] - points.xs[i]
        val dy = points.ys[i + 1] - points.ys[i]
        val a = dx * dx + dy * dy
        if (a == 0f) return emptyList()
        val b = 2 * (ax * dx + ay * dy)
        val cc = ax * ax + ay * ay - c.radius * c.radius
        val disc = b * b - 4 * a * cc
        if (disc <= 0f) return emptyList() // misses or only grazes the boundary
        val root = sqrt(disc)
        return listOf((-b - root) / (2 * a), (-b + root) / (2 * a)).filter { it > 0f && it < 1f }
    }

    private fun dist2(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = ax - bx
        val dy = ay - by
        return dx * dx + dy * dy
    }

    private fun segmentDist2(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return dist2(px, py, ax + t * dx, ay + t * dy)
    }

    /** Accumulates samples of one remaining piece, including interpolated boundary samples. */
    private class PieceBuilder(private val src: StrokePoints) {
        private val xs = ArrayList<Float>()
        private val ys = ArrayList<Float>()
        private val times = ArrayList<Long>()
        private val pressures = src.pressures?.let { ArrayList<Float>() }
        private val tilts = src.tilts?.let { ArrayList<Float>() }
        private val orientations = src.orientations?.let { ArrayList<Float>() }

        fun addSample(i: Int) = addInterpolated(i, 0f)

        fun addInterpolated(i: Int, t: Float) {
            val j = if (t == 0f) i else i + 1
            fun lerp(values: FloatArray) = values[i] + (values[j] - values[i]) * t
            xs += lerp(src.xs)
            ys += lerp(src.ys)
            times += src.timesMillis[i] + ((src.timesMillis[j] - src.timesMillis[i]) * t).toLong()
            src.pressures?.let { pressures!! += lerp(it) }
            src.tilts?.let { tilts!! += lerp(it) }
            src.orientations?.let { orientations!! += lerp(it) }
        }

        fun build(): StrokePoints? {
            if (xs.size < 2) return null
            val t0 = times.first()
            return StrokePoints(
                xs = xs.toFloatArray(),
                ys = ys.toFloatArray(),
                timesMillis = LongArray(times.size) { times[it] - t0 },
                pressures = pressures?.toFloatArray(),
                tilts = tilts?.toFloatArray(),
                orientations = orientations?.toFloatArray(),
            )
        }
    }
}
