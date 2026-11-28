package it.tratto.notes.core.data

import it.tratto.notes.core.database.NotebookDao
import it.tratto.notes.core.database.NotebookEntity
import it.tratto.notes.core.database.PageDao
import it.tratto.notes.core.database.PageEntity
import it.tratto.notes.core.database.StrokeDao
import it.tratto.notes.core.database.TextBoxDao
import it.tratto.notes.core.database.TransactionDao
import it.tratto.notes.core.format.Library
import it.tratto.notes.core.format.NotebookJson
import it.tratto.notes.core.format.NotebookMeta
import it.tratto.notes.core.format.NotebookState
import it.tratto.notes.core.format.PageEntry
import it.tratto.notes.core.format.PageState
import it.tratto.notes.core.model.HybridClock
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The notebooks of this device for sync (docs/SYNC.md), read from and written to the database directly: a change
 * that comes from the cloud is not this device's change and is not sent back.
 */
internal class RoomLibrary @Inject constructor(
    private val notebooks: NotebookDao,
    private val pages: PageDao,
    private val strokes: StrokeDao,
    private val textBoxes: TextBoxDao,
    private val tx: TransactionDao,
    private val clock: HybridClock,
    private val content: NotebookContentRepository,
) : Library {

    override suspend fun notebooks(): List<NotebookState> {
        content.flush() // what was just written is part of it
        return notebooks.all().map { notebook ->
            val pageRows = pages.pagesOf(notebook.id)
            val strokesByPage = strokes.strokesOfNotebook(notebook.id).groupBy { it.pageId }
            val boxesByPage = textBoxes.textBoxesOfNotebook(notebook.id).groupBy { it.pageId }
            withContext(Dispatchers.Default) {
                val entries = pageRows.map { PageEntry(it.id, NotebookJson.pageFile(it.id), it.background, it.width, it.height) }
                NotebookState(
                    NotebookMeta(
                        id = notebook.id,
                        title = notebook.title,
                        cover = NotebookJson.hexOf(notebook.coverArgb),
                        pages = entries,
                        trashed = notebook.deletedAt != null,
                    ),
                    entries.associate { entry ->
                        entry.file to PageState(
                            strokesByPage[entry.id].orEmpty().map { it.toModel() },
                            boxesByPage[entry.id].orEmpty().map { it.toModel() },
                        )
                    },
                )
            }
        }
    }

    override suspend fun save(state: NotebookState) = tx.inTransaction {
        val hlc = clock.now()
        val now = HybridClock.millisOf(hlc)
        val id = state.id
        val meta = state.meta
        val existing = notebooks.get(id)
        notebooks.upsert(
            NotebookEntity(
                id = id,
                title = meta.title,
                coverArgb = NotebookJson.colorOf(meta.cover) ?: existing?.coverArgb ?: DEFAULT_COVER,
                sortOrder = existing?.sortOrder ?: ((notebooks.maxSortOrder() ?: 0.0) + 1.0),
                createdAt = existing?.createdAt ?: now,
                updatedAt = hlc,
                deletedAt = if (meta.trashed) existing?.deletedAt ?: hlc else null,
            ),
        )
        val wantedPages = meta.pages.mapNotNull { it.id }.toSet()
        meta.pages.forEachIndexed { index, entry ->
            val pageId = entry.id ?: return@forEachIndexed
            val old = pages.get(pageId)
            pages.upsert(PageEntity(pageId, id, index + 1.0, entry.background, entry.width, entry.height, old?.createdAt ?: now, hlc))
        }
        pages.pagesOf(id).filter { it.id !in wantedPages }.forEach { pages.upsert(it.copy(updatedAt = hlc, deletedAt = hlc)) }

        val wantedStrokes = state.pages.values.flatMap { it.strokes }
        val liveStrokes = strokes.strokesOfNotebook(id).mapTo(HashSet()) { it.id }
        val wantedStrokeIds = wantedStrokes.mapTo(HashSet()) { it.id.value.toString() }
        liveStrokes.filter { it !in wantedStrokeIds }.takeIf { it.isNotEmpty() }?.let { strokes.markDeleted(it, hlc) }
        wantedStrokes.filter { it.id.value.toString() !in liveStrokes }.forEach { strokes.upsert(it.toEntity(hlc)) }

        val wantedBoxes = state.pages.values.flatMap { it.boxes }
        val liveBoxes = textBoxes.textBoxesOfNotebook(id).associateBy { it.id }
        val wantedBoxIds = wantedBoxes.mapTo(HashSet()) { it.id.value.toString() }
        liveBoxes.keys.filter { it !in wantedBoxIds }.forEach { textBoxes.markDeleted(it, hlc) }
        wantedBoxes.filter { box -> liveBoxes[box.id.value.toString()]?.toModel() != box }.forEach { textBoxes.upsert(it.toEntity(hlc)) }
    }

    override suspend fun delete(notebookId: String) = notebooks.deleteForever(notebookId)

    private companion object {
        const val DEFAULT_COVER = 0xFF2F3E5C.toInt()
    }
}
