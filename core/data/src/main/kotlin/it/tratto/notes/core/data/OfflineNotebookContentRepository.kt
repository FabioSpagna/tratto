package it.tratto.notes.core.data

import it.tratto.notes.core.database.ChangeLogDao
import it.tratto.notes.core.database.PageDao
import it.tratto.notes.core.database.PageEntity
import it.tratto.notes.core.database.StrokeDao
import it.tratto.notes.core.database.TextBoxDao
import it.tratto.notes.core.database.TransactionDao
import it.tratto.notes.core.model.HybridClock
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import android.util.Log
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Singleton
internal class OfflineNotebookContentRepository @Inject constructor(
    private val pages: PageDao,
    private val strokes: StrokeDao,
    private val textBoxes: TextBoxDao,
    private val changeLog: ChangeLogDao,
    private val tx: TransactionDao,
    private val clock: HybridClock,
    @ApplicationScope scope: CoroutineScope,
) : NotebookContentRepository {

    /** Single consumer: writes are stored in the order they were made. */
    private val writes = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (write in writes) {
                runCatching { write() }.onFailure { Log.e(TAG, "Autosave failed", it) }
            }
        }
    }

    override suspend fun load(id: NotebookId): NotebookContent {
        flush()
        var pageRows = pages.pagesOf(id.key)
        if (pageRows.isEmpty()) {
            val hlc = clock.now()
            val first = Page(PageId.new(), PageBackground.LINED)
            tx.inTransaction {
                pages.upsert(first.toEntity(id.key, 1.0, HybridClock.millisOf(hlc), hlc))
                changeLog.insert(listOf(change(PAGE, first.id.key, hlc)))
            }
            pageRows = pages.pagesOf(id.key)
        }
        val strokeRows = strokes.strokesOfNotebook(id.key)
        val boxRows = textBoxes.textBoxesOfNotebook(id.key)
        return withContext(Dispatchers.Default) {
            NotebookContent(
                pages = pageRows.map { it.toModel() },
                strokes = strokeRows.map { it.toModel() }.groupBy { it.pageId },
                textBoxes = boxRows.map { it.toModel() }.groupBy { it.pageId },
            )
        }
    }

    override suspend fun strokes(ids: List<StrokeId>): List<Stroke> {
        if (ids.isEmpty()) return emptyList()
        flush()
        val rows = strokes.strokesByIds(ids.map { it.value.toString() })
        return withContext(Dispatchers.Default) { rows.map { it.toModel() } }
    }

    override fun saveStrokeEdit(pageId: PageId, removed: List<Stroke>, added: List<Stroke>) = enqueue {
        val hlc = clock.now()
        val entities = withContext(Dispatchers.Default) { added.map { it.toEntity(hlc) } }
        tx.inTransaction {
            if (removed.isNotEmpty()) strokes.markDeleted(removed.map { it.id.value.toString() }, hlc)
            if (entities.isNotEmpty()) {
                // Undo restores strokes that are already stored as tombstones.
                val existing = strokes.existingIds(entities.map { it.id }).toSet()
                if (existing.isNotEmpty()) strokes.restore(existing.toList(), hlc)
                strokes.insert(entities.filter { it.id !in existing })
            }
            changeLog.insert((removed + added).map { change(STROKE, it.id.value.toString(), hlc) })
        }
    }

    override fun addPage(notebookId: NotebookId, page: Page, afterPageId: PageId?) = enqueue {
        tx.inTransaction {
            val ordered = pages.pagesOf(notebookId.key)
            val index = ordered.indexOfFirst { it.id == afterPageId?.key }
            val order = when {
                ordered.isEmpty() -> 1.0
                index < 0 -> ordered.last().sortOrder + 1.0
                index == ordered.lastIndex -> ordered[index].sortOrder + 1.0
                else -> (ordered[index].sortOrder + ordered[index + 1].sortOrder) / 2
            }
            val hlc = clock.now()
            pages.upsert(page.toEntity(notebookId.key, order, HybridClock.millisOf(hlc), hlc))
            changeLog.insert(listOf(change(PAGE, page.id.key, hlc)))
        }
    }

    override fun setBackground(page: Page) = updatePage(page.id) { it.copy(background = page.background.name) }

    override fun deletePage(pageId: PageId) = updatePage(pageId) { it.copy(deletedAt = clock.now()) }

    override fun restorePage(pageId: PageId) = updatePage(pageId) { it.copy(deletedAt = null) }

    override fun movePage(pageId: PageId, previous: PageId?, next: PageId?) = enqueue {
        tx.inTransaction {
            val before = previous?.let { pages.get(it.key)?.sortOrder }
            val after = next?.let { pages.get(it.key)?.sortOrder }
            val order = when {
                before != null && after != null -> (before + after) / 2
                before != null -> before + 1.0
                after != null -> after - 1.0
                else -> return@inTransaction
            }
            val current = pages.get(pageId.key) ?: return@inTransaction
            val hlc = clock.now()
            pages.upsert(current.copy(sortOrder = order, updatedAt = hlc))
            changeLog.insert(listOf(change(PAGE, pageId.key, hlc)))
        }
    }

    override fun saveTextBox(textBox: TextBox) = enqueue {
        val hlc = clock.now()
        tx.inTransaction {
            textBoxes.upsert(textBox.toEntity(hlc))
            changeLog.insert(listOf(change(TEXT_BOX, textBox.id.value.toString(), hlc)))
        }
    }

    override fun deleteTextBox(id: TextBoxId) = enqueue {
        val hlc = clock.now()
        tx.inTransaction {
            textBoxes.markDeleted(id.value.toString(), hlc)
            changeLog.insert(listOf(change(TEXT_BOX, id.value.toString(), hlc)))
        }
    }

    override suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        writes.send { done.complete(Unit) }
        done.await()
    }

    private fun updatePage(pageId: PageId, transform: (PageEntity) -> PageEntity) =
        enqueue {
            tx.inTransaction {
                val current = pages.get(pageId.key) ?: return@inTransaction
                val hlc = clock.now()
                pages.upsert(transform(current).copy(updatedAt = hlc))
                changeLog.insert(listOf(change(PAGE, pageId.key, hlc)))
            }
        }

    private fun enqueue(write: suspend () -> Unit) {
        writes.trySend(write)
    }
}

private const val TAG = "TrattoData"
