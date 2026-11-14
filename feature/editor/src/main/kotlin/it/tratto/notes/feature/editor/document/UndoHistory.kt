package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.PageId

/** Unlimited undo/redo, kept separately for each page. */
class UndoHistory {
    private val undo = HashMap<PageId, ArrayDeque<Edit>>()
    private val redo = HashMap<PageId, ArrayDeque<Edit>>()

    fun record(edit: Edit) {
        if (edit.isEmpty) return
        undo.getOrPut(edit.pageId) { ArrayDeque() }.addLast(edit)
        redo[edit.pageId]?.clear()
    }

    fun canUndo(pageId: PageId) = undo[pageId]?.isNotEmpty() == true
    fun canRedo(pageId: PageId) = redo[pageId]?.isNotEmpty() == true

    /** Returns the edit to apply to undo the last change on [pageId], or null if there is nothing to undo. */
    fun undo(pageId: PageId): Edit? {
        val edit = undo[pageId]?.removeLastOrNull() ?: return null
        redo.getOrPut(pageId) { ArrayDeque() }.addLast(edit)
        return edit.inverse()
    }

    /** Returns the edit to apply to redo the last undone change on [pageId], or null. */
    fun redo(pageId: PageId): Edit? {
        val edit = redo[pageId]?.removeLastOrNull() ?: return null
        undo.getOrPut(pageId) { ArrayDeque() }.addLast(edit)
        return edit
    }
}
