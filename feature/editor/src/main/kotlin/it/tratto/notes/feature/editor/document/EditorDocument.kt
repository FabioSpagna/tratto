package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBox

/**
 * One change to a page: strokes removed and strokes added. Every editing action (pen stroke, eraser gesture,
 * undo, redo) is an [Edit], so undo is just applying the inverse. Stacking order comes from [Stroke.z].
 */
data class Edit(
    val pageId: PageId,
    val removed: List<Stroke>,
    val added: List<Stroke>,
    val textBoxesAdded: List<TextBox> = emptyList(),
    val textBoxesRemoved: List<TextBox> = emptyList(),
) {
    fun inverse() = Edit(pageId, removed = added, added = removed, textBoxesAdded = textBoxesRemoved, textBoxesRemoved = textBoxesAdded)
    val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty() && textBoxesAdded.isEmpty() && textBoxesRemoved.isEmpty()
}

/** Immutable notebook content shown by the editor: ordered pages and their strokes sorted by z. */
data class EditorDocument(
    val pages: List<Page>,
    val strokes: Map<PageId, List<Stroke>> = emptyMap(),
    val textBoxes: Map<PageId, List<TextBox>> = emptyMap(),
) {
    fun strokesOf(pageId: PageId): List<Stroke> = strokes[pageId].orEmpty()

    /** z for a stroke drawn now on top of [pageId]. */
    fun nextZ(pageId: PageId): Double = (strokesOf(pageId).lastOrNull()?.z ?: 0.0) + 1.0

    fun apply(edit: Edit): EditorDocument {
        if (edit.isEmpty) return this
        val removedIds = edit.removed.mapTo(HashSet()) { it.id }
        val updated = (strokesOf(edit.pageId).filterNot { it.id in removedIds } + edit.added).sortedBy { it.z }
        var result = copy(strokes = strokes + (edit.pageId to updated))
        edit.textBoxesRemoved.forEach { result = result.withoutTextBox(it) }
        edit.textBoxesAdded.forEach { result = result.withTextBox(it) }
        return result
    }

    fun withPageAppended(page: Page = Page(PageId.new())): EditorDocument = copy(pages = pages + page)

    fun textBoxesOf(pageId: PageId): List<TextBox> = textBoxes[pageId].orEmpty()

    fun withTextBox(box: TextBox): EditorDocument =
        copy(textBoxes = textBoxes + (box.pageId to (textBoxesOf(box.pageId).filterNot { it.id == box.id } + box)))

    fun withoutTextBox(box: TextBox): EditorDocument =
        copy(textBoxes = textBoxes + (box.pageId to textBoxesOf(box.pageId).filterNot { it.id == box.id }))

    fun withPage(page: Page): EditorDocument = copy(pages = pages.map { if (it.id == page.id) page else it })

    companion object {
        fun blank(pageCount: Int): EditorDocument = EditorDocument(List(pageCount) { Page(PageId.new()) })
    }
}
