package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.inkcodec.EraserGeometry
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId

enum class EraserMode { WHOLE_STROKE, PARTIAL }

/**
 * Accumulates one eraser gesture on one page so that it becomes a single undoable [Edit]: strokes that existed
 * before the gesture go to `removed`, pieces created and possibly erased again during the gesture never leave a trace.
 */
class EraseSession(
    val pageId: PageId,
    private val mode: EraserMode,
    /** Page strokes when the gesture starts: their positions let undo restore the stacking order. */
    private val initialStrokes: List<Stroke>,
    private val clockMillis: () -> Long,
) {
    private val removedOriginals = LinkedHashMap<StrokeId, Stroke>()
    private val createdPieces = LinkedHashSet<StrokeId>()

    /** Erases with [circle] (page coordinates) on [strokes]; returns the edit to apply now, or null if nothing changed. */
    fun eraseAt(strokes: List<Stroke>, circle: EraserCircle): Edit? {
        val area = Bounds(circle.x - circle.radius, circle.y - circle.radius, circle.x + circle.radius, circle.y + circle.radius)
        val removed = mutableListOf<Stroke>()
        val added = mutableListOf<Stroke>()
        for (stroke in strokes) {
            if (!stroke.coveredBounds.intersects(area)) continue
            val radius = stroke.size / 2f
            when (mode) {
                EraserMode.WHOLE_STROKE -> if (EraserGeometry.touches(stroke.points, radius, circle)) removed += stroke
                EraserMode.PARTIAL -> EraserGeometry.cut(stroke.points, radius, circle)?.let { pieces ->
                    removed += stroke
                    added += pieces.map { stroke.copy(id = StrokeId.new(), points = it, createdAtMillis = clockMillis()) }
                }
            }
        }
        if (removed.isEmpty()) return null
        removed.forEach { if (!createdPieces.remove(it.id)) removedOriginals[it.id] = it }
        added.forEach { createdPieces += it.id }
        return Edit(pageId, removed, added)
    }

    /** The whole gesture as one edit, with z-positions, given the page strokes at the end of the gesture. */
    fun toEdit(finalStrokes: List<Stroke>): Edit {
        val removedAt = initialStrokes.indices.filter { initialStrokes[it].id in removedOriginals }
        val addedAt = finalStrokes.indices.filter { finalStrokes[it].id in createdPieces }
        return Edit(
            pageId = pageId,
            removed = removedAt.map { initialStrokes[it] },
            added = addedAt.map { finalStrokes[it] },
            removedAt = removedAt,
            addedAt = addedAt,
        )
    }
}
