package it.tratto.notes.feature.editor.text

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Stroke
import kotlin.math.hypot

/**
 * Separates drawings from handwriting before automatic conversion, relative to the user's usual line height:
 * a stroke is a drawing when it is much taller than writing, a long straight line (arrows, underlines, box sides)
 * or a large closed shape (boxes, circles). Writing inside or touching a drawing (labels of a diagram) stays ink too.
 */
object DrawingFilter {

    data class Split(val text: List<Stroke>, val drawing: List<Stroke>)

    /** Splits the new [strokes]; drawings already on the page ([pageStrokes]) also keep nearby writing as ink. */
    fun split(strokes: List<Stroke>, pageStrokes: List<Stroke>, usualLineHeight: Float): Split {
        val shapes = strokes.filterTo(HashSet()) { isShape(it, usualLineHeight) }
        val areas = (shapes + pageStrokes.filter { it !in strokes && isShape(it, usualLineHeight) })
            .map { it.points.bounds().inflate(usualLineHeight * NEAR) }
        if (areas.isEmpty()) return Split(strokes, emptyList())
        val (drawing, text) = strokes.partition { stroke ->
            stroke in shapes || stroke.points.bounds().let { b -> areas.any { it.intersects(b) } }
        }
        return Split(text, drawing)
    }

    fun isShape(stroke: Stroke, usual: Float): Boolean {
        val p = stroke.points
        if (p.size < 2) return false
        val b = p.bounds()
        val height = b.maxY - b.minY
        val diagonal = hypot(b.maxX - b.minX, height)
        val chord = hypot(p.xs.last() - p.xs.first(), p.ys.last() - p.ys.first())
        val length = pathLength(stroke)
        val tall = height > usual * TALL
        val longStraight = chord > usual * LONG_LINE && chord / length > STRAIGHTNESS
        val closed = diagonal > usual * CLOSED_SIZE && chord < diagonal * CLOSED_GAP && length > diagonal * 2f
        return tall || longStraight || closed
    }

    private fun pathLength(stroke: Stroke): Float {
        val p = stroke.points
        var length = 0f
        for (i in 1 until p.size) length += hypot(p.xs[i] - p.xs[i - 1], p.ys[i] - p.ys[i - 1])
        return length.coerceAtLeast(1e-3f)
    }

    private fun Bounds.intersects(o: Bounds) = minX <= o.maxX && o.minX <= maxX && minY <= o.maxY && o.minY <= maxY

    /** Taller than a big heading (headings go up to ~3x the usual line). */
    private const val TALL = 3.2f
    private const val LONG_LINE = 2.5f
    private const val STRAIGHTNESS = 0.92f
    private const val CLOSED_SIZE = 1.6f
    private const val CLOSED_GAP = 0.25f
    private const val NEAR = 0.5f
}
