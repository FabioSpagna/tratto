package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.inkcodec.EraserGeometry
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId

/** What the eraser removes: the stroke it touches, only the part under it, the whole word, or what a loop encloses. */
enum class EraserMode { WHOLE_STROKE, PARTIAL, WORD, AREA }

/**
 * Accumulates one eraser gesture on one page so that it becomes a single undoable [Edit]: strokes that existed
 * before the gesture go to `removed`, pieces created and possibly erased again during the gesture never leave a trace.
 * Pieces of a partially erased stroke take z values between the stroke and the next one, keeping the stacking order.
 */
class EraseSession(val pageId: PageId, private val mode: EraserMode, private val clockMillis: () -> Long) {
    private val removedOriginals = LinkedHashMap<StrokeId, Stroke>()
    private val createdPieces = LinkedHashSet<StrokeId>()
    /** Handwritten words of the page as the gesture started (word mode), by stroke. */
    private var wordOf: Map<StrokeId, List<Stroke>>? = null

    /** Erases with [circle] (page coordinates) on [strokes] (sorted by z); returns the edit to apply, or null. */
    fun eraseAt(strokes: List<Stroke>, circle: EraserCircle): Edit? {
        val area = Bounds(circle.x - circle.radius, circle.y - circle.radius, circle.x + circle.radius, circle.y + circle.radius)
        val removed = LinkedHashSet<Stroke>()
        val added = mutableListOf<Stroke>()
        strokes.forEachIndexed { index, stroke ->
            if (!stroke.coveredBounds.intersects(area)) return@forEachIndexed
            val radius = stroke.size / 2f
            when (mode) {
                EraserMode.WHOLE_STROKE, EraserMode.AREA -> if (EraserGeometry.touches(stroke.points, radius, circle)) removed += stroke
                EraserMode.WORD -> if (EraserGeometry.touches(stroke.points, radius, circle)) removed += wordsOf(strokes)[stroke.id].orEmpty()
                EraserMode.PARTIAL -> EraserGeometry.cut(stroke.points, radius, circle)?.let { pieces ->
                    removed += stroke
                    val nextZ = strokes.getOrNull(index + 1)?.z ?: (stroke.z + 1.0)
                    added += pieces.mapIndexed { i, points ->
                        stroke.copy(
                            id = StrokeId.new(),
                            points = points,
                            createdAtMillis = clockMillis(),
                            z = stroke.z + (nextZ - stroke.z) * i / pieces.size,
                        )
                    }
                }
            }
        }
        if (removed.isEmpty()) return null
        removed.forEach { if (!createdPieces.remove(it.id)) removedOriginals[it.id] = it }
        added.forEach { createdPieces += it.id }
        return Edit(pageId, removed.toList(), added)
    }

    /** Words are grouped once per gesture: the page only loses strokes while erasing. */
    private fun wordsOf(strokes: List<Stroke>): Map<StrokeId, List<Stroke>> = wordOf ?: SelectionGeometry.wordsInReadingOrder(strokes)
        .flatMap { word -> word.map { it.id to word } }.toMap().also { wordOf = it }

    /** The whole gesture as one edit, given the page strokes at the end of the gesture. */
    fun toEdit(finalStrokes: List<Stroke>): Edit =
        Edit(pageId, removedOriginals.values.toList(), finalStrokes.filter { it.id in createdPieces })
}
