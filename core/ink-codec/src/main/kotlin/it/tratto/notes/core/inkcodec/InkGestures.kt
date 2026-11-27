package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.StrokePoints
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/** Pen gestures recognized from a single stroke's shape (page units, pure Kotlin). */
object InkGestures {

    /**
     * A scribble (scratch-out): the pen goes back and forth sideways over the same place, or zig-zags up and down
     * with straight, full-height strokes. Returns its bounds or null. A straight line is never a scribble, so
     * underlines and strike-throughs stay ink.
     */
    fun scribble(points: StrokePoints): Bounds? {
        if (points.size < MIN_SCRIBBLE_POINTS) return null
        val b = points.bounds()
        val w = b.maxX - b.minX
        val h = b.maxY - b.minY
        if (maxOf(w, h) < MIN_SCRIBBLE_SIZE) return null
        val sideways = turningPoints(points.xs, w * MIN_SWING)
        if (sideways.size - 2 >= MIN_SIDEWAYS_REVERSALS) return b
        val upDown = turningPoints(points.ys, h * MIN_SWING)
        val zigzag = upDown.size - 2 >= MIN_ZIGZAG_REVERSALS &&
            upDown.zipWithNext().all { (from, to) -> straightness(points, from, to) >= MIN_RUN_STRAIGHTNESS }
        return b.takeIf { zigzag && w >= h * MIN_ZIGZAG_WIDTH }
    }

    /**
     * An insertion caret "∧": two straight strokes up to an apex and down again, left to right. Returns the apex x and
     * the caret's bottom y, or null.
     */
    fun caret(points: StrokePoints): Pair<Float, Float>? {
        val n = points.size
        if (n < MIN_CARET_POINTS) return null
        val b = points.bounds()
        val w = b.maxX - b.minX
        val h = b.maxY - b.minY
        if (h < MIN_CARET_HEIGHT || w < h * MIN_CARET_WIDTH || w > h * MAX_CARET_WIDTH) return null
        val apex = points.ys.indices.minBy { points.ys[it] }
        val t = apex.toFloat() / (n - 1)
        val feetLow = points.ys[0] >= b.maxY - h * FOOT_BAND && points.ys[n - 1] >= b.maxY - h * FOOT_BAND
        val leftToRight = points.xs[0] < points.xs[apex] && points.xs[apex] < points.xs[n - 1]
        val straight = straightness(points, 0, apex) >= MIN_RUN_STRAIGHTNESS && straightness(points, apex, n - 1) >= MIN_RUN_STRAIGHTNESS
        if (t < MIN_APEX_POSITION || t > 1f - MIN_APEX_POSITION || !feetLow || !leftToRight || !straight) return null
        return points.xs[apex] to b.maxY
    }

    /** A straight line (underline, strike-through, rule): longer than a letter stroke and nearly as long as its path. */
    fun straightLine(points: StrokePoints): Boolean {
        if (points.size < 2) return false
        val chord = hypot(points.xs.last() - points.xs.first(), points.ys.last() - points.ys.first())
        return chord >= MIN_LINE_LENGTH && straightness(points, 0, points.size - 1) >= MIN_LINE_STRAIGHTNESS
    }

    /** True when [cover] (a scribble) spans most of [target]: half its width and a good part of its height. */
    fun covers(cover: Bounds, target: Bounds): Boolean {
        val width = (target.maxX - target.minX).coerceAtLeast(1f)
        val height = (target.maxY - target.minY).coerceAtLeast(1f)
        val across = minOf(cover.maxX, target.maxX) - maxOf(cover.minX, target.minX)
        val down = minOf(cover.maxY, target.maxY) - maxOf(cover.minY, target.minY)
        return across >= width * MIN_COVER_WIDTH && down >= height * MIN_COVER_HEIGHT
    }

    /**
     * Indices where the values turn back after moving at least [swing] (small wobbles ignored), plus the first and
     * last index: n turning points = n - 2 reversals.
     */
    internal fun turningPoints(values: FloatArray, swing: Float): List<Int> {
        val turns = mutableListOf(0)
        if (swing <= 0f) return turns
        var direction = 0f
        var peak = 0
        for (i in 1 until values.size) {
            val v = values[i]
            when {
                direction == 0f -> if (abs(v - values[0]) >= swing) {
                    direction = sign(v - values[0])
                    peak = i
                }
                direction * (v - values[peak]) > 0f -> peak = i
                abs(v - values[peak]) >= swing -> {
                    turns += peak
                    direction = -direction
                    peak = i
                }
            }
        }
        if (turns.last() != values.lastIndex) turns += values.lastIndex
        return turns
    }

    /** Chord over path length between samples [from] and [to]: 1 for a straight run. */
    private fun straightness(points: StrokePoints, from: Int, to: Int): Float {
        if (to <= from) return 1f
        var path = 0f
        for (i in from + 1..to) path += hypot(points.xs[i] - points.xs[i - 1], points.ys[i] - points.ys[i - 1])
        if (path == 0f) return 1f
        return hypot(points.xs[to] - points.xs[from], points.ys[to] - points.ys[from]) / path
    }

    private const val MIN_SCRIBBLE_POINTS = 8
    private const val MIN_SCRIBBLE_SIZE = 16f
    /** A reversal counts when the pen went back at least this share of the scribble's extent. */
    private const val MIN_SWING = 0.5f
    /** Back and forth sideways: 4 passes over the word. */
    private const val MIN_SIDEWAYS_REVERSALS = 3
    /** Up and down while moving on: 5 strokes (cursive humps rarely have that many straight full-height ones). */
    private const val MIN_ZIGZAG_REVERSALS = 4
    private const val MIN_RUN_STRAIGHTNESS = 0.85f
    private const val MIN_ZIGZAG_WIDTH = 0.6f
    private const val MIN_LINE_LENGTH = 40f
    private const val MIN_LINE_STRAIGHTNESS = 0.95f
    private const val MIN_COVER_WIDTH = 0.5f
    private const val MIN_COVER_HEIGHT = 0.4f
    private const val MIN_CARET_POINTS = 5
    private const val MIN_CARET_HEIGHT = 8f
    private const val MIN_CARET_WIDTH = 0.4f
    private const val MAX_CARET_WIDTH = 2.5f
    /** Both feet of the caret within this share of its height from its bottom. */
    private const val FOOT_BAND = 0.35f
    private const val MIN_APEX_POSITION = 0.2f
}
