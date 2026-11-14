package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke

/**
 * One change to a page: strokes removed and strokes added. Every editing action (pen stroke, eraser gesture,
 * undo, redo) is an [Edit], so undo is just applying the inverse.
 *
 * [removedAt] are the z-positions of [removed] in the page before the edit; [addedAt] the z-positions of [added]
 * after it. When known, they let undo/redo restore the exact stacking order (e.g. a highlighter under the ink).
 */
data class Edit(
    val pageId: PageId,
    val removed: List<Stroke>,
    val added: List<Stroke>,
    val removedAt: List<Int>? = null,
    val addedAt: List<Int>? = null,
) {
    fun inverse() = Edit(pageId, removed = added, added = removed, removedAt = addedAt, addedAt = removedAt)
    val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty()
}

/** Immutable notebook content shown by the editor: ordered pages and their strokes in z-order. */
data class EditorDocument(
    val pages: List<Page>,
    val strokes: Map<PageId, List<Stroke>> = emptyMap(),
) {
    fun strokesOf(pageId: PageId): List<Stroke> = strokes[pageId].orEmpty()

    /**
     * Applies [edit]. Added strokes go to [Edit.addedAt] when known; otherwise they take the z-position of the first
     * removed stroke (a partially erased stroke keeps its place), or are appended on top.
     */
    fun apply(edit: Edit): EditorDocument {
        if (edit.isEmpty) return this
        val current = strokesOf(edit.pageId)
        val removedIds = edit.removed.mapTo(HashSet()) { it.id }
        val kept = current.filterNot { it.id in removedIds }
        val positions = edit.addedAt
        val updated = when {
            positions != null && positions.size == edit.added.size -> kept.toMutableList().apply {
                edit.added.zip(positions).sortedBy { it.second }.forEach { (stroke, at) -> add(at.coerceIn(0, size), stroke) }
            }
            else -> {
                val firstRemoved = current.indexOfFirst { it.id in removedIds }
                if (firstRemoved < 0) {
                    kept + edit.added
                } else {
                    val position = current.subList(0, firstRemoved).count { it.id !in removedIds }
                    kept.subList(0, position) + edit.added + kept.subList(position, kept.size)
                }
            }
        }
        return copy(strokes = strokes + (edit.pageId to updated))
    }

    fun withPageAppended(page: Page = Page(PageId.new())): EditorDocument = copy(pages = pages + page)

    companion object {
        fun blank(pageCount: Int): EditorDocument = EditorDocument(List(pageCount) { Page(PageId.new()) })
    }
}
