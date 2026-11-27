package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.inkcodec.InkGestures
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType

/** What a scribble deletes: whole handwritten words and typed pieces ([pieces] = characters as shown per box). */
data class ScribbleTargets(val strokes: List<Stroke>, val pieces: Map<TextBoxId, List<IntRange>>, val areas: List<Bounds>) {
    val isEmpty: Boolean get() = strokes.isEmpty() && pieces.isEmpty()
}

/** Scratch-out on a page: the words a scribble covers for the most part go, whole (docs: design "Cancellare A"). */
object ScribbleErase {

    /**
     * Targets of a scribble with [scribble] bounds over [pageStrokes] (without the scribble itself) and the typed
     * [pieces] of each box. Only the band of lines the scribble crosses is grouped into words, so it stays cheap
     * enough to run while the pen moves.
     */
    fun targets(scribble: Bounds, pageStrokes: List<Stroke>, pieces: Map<TextBoxId, List<PlacedWord>>): ScribbleTargets {
        val band = pageStrokes.filter { s ->
            s.tool != ToolType.HIGHLIGHTER && s.points.bounds().let { it.maxY >= scribble.minY && it.minY <= scribble.maxY }
        }
        val words = SelectionGeometry.wordsInReadingOrder(band)
            .filter { InkGestures.covers(scribble, SelectionGeometry.boundsOf(it)) }
        val typed = pieces.mapValues { (_, placed) -> placed.filter { InkGestures.covers(scribble, it.bounds) } }.filterValues { it.isNotEmpty() }
        return ScribbleTargets(
            strokes = words.flatten(),
            pieces = typed.mapValues { (_, placed) -> placed.map { it.shown } },
            areas = words.map(SelectionGeometry::boundsOf) + typed.values.flatten().map { it.bounds },
        )
    }
}
