package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke

/**
 * One change to a page: strokes removed and strokes added. Every editing action (pen stroke, eraser gesture,
 * undo, redo) is an [Edit], so undo is just applying the inverse.
 */
data class Edit(val pageId: PageId, val removed: List<Stroke>, val added: List<Stroke>) {
    fun inverse() = Edit(pageId, removed = added, added = removed)
    val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty()
}

/** Immutable notebook content shown by the editor: ordered pages and their strokes in z-order. */
data class EditorDocument(
    val pages: List<Page>,
    val strokes: Map<PageId, List<Stroke>> = emptyMap(),
) {
    fun strokesOf(pageId: PageId): List<Stroke> = strokes[pageId].orEmpty()

    /**
     * Applies [edit]. Added strokes take the z-position of the first removed stroke (so a partially erased stroke
     * keeps its place in the stacking order); otherwise they are appended on top.
     */
    fun apply(edit: Edit): EditorDocument {
        if (edit.isEmpty) return this
        val current = strokesOf(edit.pageId)
        val removedIds = edit.removed.mapTo(HashSet()) { it.id }
        val insertAt = current.indexOfFirst { it.id in removedIds }.takeIf { it >= 0 }
        val kept = current.filterNot { it.id in removedIds }
        val updated = if (insertAt == null) {
            kept + edit.added
        } else {
            val position = current.subList(0, insertAt).count { it.id !in removedIds }
            kept.subList(0, position) + edit.added + kept.subList(position, kept.size)
        }
        return copy(strokes = strokes + (edit.pageId to updated))
    }

    fun withPageAppended(page: Page = Page(PageId.new())): EditorDocument = copy(pages = pages + page)

    companion object {
        fun blank(pageCount: Int): EditorDocument = EditorDocument(List(pageCount) { Page(PageId.new()) })
    }
}
