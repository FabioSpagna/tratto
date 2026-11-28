package it.tratto.notes.core.data

import it.tratto.notes.core.model.Notebook
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import kotlinx.coroutines.flow.Flow

/** Notebook library: list, create, rename, recolor, reorder, trash. */
interface NotebookRepository {
    fun observeNotebooks(): Flow<List<Notebook>>
    fun observeTrash(): Flow<List<Notebook>>
    fun observeTitle(id: NotebookId): Flow<String?>

    /** Creates a notebook with one blank page and returns its id. */
    suspend fun create(title: String, coverArgb: Int): NotebookId
    suspend fun rename(id: NotebookId, title: String)
    suspend fun setCover(id: NotebookId, coverArgb: Int)

    /** Moves the notebook one position earlier (-1) or later (+1) in the library. */
    suspend fun move(id: NotebookId, delta: Int)
    suspend fun moveToTrash(id: NotebookId)
    suspend fun restore(id: NotebookId)
    suspend fun deleteForever(id: NotebookId)
    suspend fun emptyTrash()
}

/** Pages and strokes of one notebook, as loaded by the editor. */
data class NotebookContent(val pages: List<Page>, val strokes: Map<PageId, List<Stroke>>, val textBoxes: Map<PageId, List<TextBox>> = emptyMap())

/**
 * Editor persistence. Writes are queued and applied in order on an application-wide scope, so they complete even
 * if the editor is closed right after the last stroke (autosave).
 */
interface NotebookContentRepository {
    /** Loads and decodes the notebook off the main thread; creates a first page if the notebook has none. */
    suspend fun load(id: NotebookId): NotebookContent

    /** Strokes by id, deleted ones included (handwriting brought back after a conversion), oldest first. */
    suspend fun strokes(ids: List<StrokeId>): List<Stroke>

    fun saveStrokeEdit(pageId: PageId, removed: List<Stroke>, added: List<Stroke>)
    fun addPage(notebookId: NotebookId, page: Page, afterPageId: PageId?)
    fun setBackground(page: Page)
    fun deletePage(pageId: PageId)
    fun restorePage(pageId: PageId)
    fun saveTextBox(textBox: TextBox)
    fun deleteTextBox(id: TextBoxId)

    /** Moves [pageId] between [previous] and [next] (null = start/end of the notebook). */
    fun movePage(pageId: PageId, previous: PageId?, next: PageId?)

    /** Suspends until every queued write is stored (for tests and graceful shutdown). */
    suspend fun flush()
}
