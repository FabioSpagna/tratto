package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.inkcodec.InkGestures
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType

/** What an erasing gesture deletes: handwritten strokes and typed pieces ([pieces] = characters as shown per box). */
data class EraseTargets(val strokes: List<Stroke>, val pieces: Map<TextBoxId, List<IntRange>>, val areas: List<Bounds>) {
    val isEmpty: Boolean get() = strokes.isEmpty() && pieces.isEmpty()
}

/** Erasing gestures drawn with the pen: a scribble over words, or a loop around an area (eraser in area mode). */
object GestureErase {

    /**
     * Targets of a scribble with [scribble] bounds over [pageStrokes] (without the scribble itself) and the typed
     * [pieces] of each box: the words it covers for the most part go, whole. Only the band of lines the scribble
     * crosses is grouped into words, so it stays cheap enough to run while the pen moves.
     */
    fun scribble(scribble: Bounds, pageStrokes: List<Stroke>, pieces: Map<TextBoxId, List<PlacedWord>>): EraseTargets {
        val band = pageStrokes.filter { s ->
            s.tool != ToolType.HIGHLIGHTER && s.points.bounds().let { it.maxY >= scribble.minY && it.minY <= scribble.maxY }
        }
        val words = SelectionGeometry.wordsInReadingOrder(band)
            .filter { InkGestures.covers(scribble, SelectionGeometry.boundsOf(it)) }
        val typed = pieces.mapValues { (_, placed) -> placed.filter { InkGestures.covers(scribble, it.bounds) } }.filterValues { it.isNotEmpty() }
        return EraseTargets(
            strokes = words.flatten(),
            pieces = typed.mapValues { (_, placed) -> placed.map { it.shown } },
            areas = words.map(SelectionGeometry::boundsOf) + typed.values.flatten().map { it.bounds },
        )
    }

    /**
     * Targets of a loop [polygon] (x0, y0, x1, y1, ..., page coordinates): every stroke mostly inside it (highlights
     * too) and every typed piece whose centre is inside.
     */
    fun area(polygon: FloatArray, pageStrokes: List<Stroke>, pieces: Map<TextBoxId, List<PlacedWord>>): EraseTargets {
        if (polygon.size < MIN_POLYGON) return EraseTargets(emptyList(), emptyMap(), emptyList())
        val box = Bounds(
            polygon.filterIndexed { i, _ -> i % 2 == 0 }.min(), polygon.filterIndexed { i, _ -> i % 2 == 1 }.min(),
            polygon.filterIndexed { i, _ -> i % 2 == 0 }.max(), polygon.filterIndexed { i, _ -> i % 2 == 1 }.max(),
        )
        val strokes = pageStrokes.filter { it.points.bounds().intersects(box) && SelectionGeometry.selects(polygon, it, AREA_SHARE) }
        val typed = pieces.mapValues { (_, placed) ->
            placed.filter { SelectionGeometry.contains(polygon, (it.bounds.minX + it.bounds.maxX) / 2, (it.bounds.minY + it.bounds.maxY) / 2) }
        }.filterValues { it.isNotEmpty() }
        return EraseTargets(
            strokes = strokes,
            pieces = typed.mapValues { (_, placed) -> placed.map { it.shown } },
            areas = strokes.map { it.points.bounds() } + typed.values.flatten().map { it.bounds },
        )
    }

    /** A loop needs three points. */
    private const val MIN_POLYGON = 6
    /** Share of a stroke's samples that must be inside the loop. */
    private const val AREA_SHARE = 0.5f
}
