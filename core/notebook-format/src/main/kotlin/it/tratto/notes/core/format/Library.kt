package it.tratto.notes.core.format

import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBox

/** One notebook as model objects: its data and each page's strokes and text, by page file name. */
data class NotebookState(val meta: NotebookMeta, val pages: Map<String, PageState>) {
    val id: String get() = requireNotNull(meta.id)
}

data class PageState(val strokes: List<Stroke>, val boxes: List<TextBox>)

/** Tratto's notebooks on this device (the database). */
interface Library {
    /** Every notebook, trashed ones included (marked in their meta). */
    suspend fun notebooks(): List<NotebookState>

    /** Makes the notebook here exactly [state] (creating it if needed). */
    suspend fun save(state: NotebookState)

    suspend fun delete(notebookId: String)
}

