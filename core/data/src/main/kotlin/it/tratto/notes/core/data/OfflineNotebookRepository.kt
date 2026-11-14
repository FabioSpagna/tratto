package it.tratto.notes.core.data

import it.tratto.notes.core.database.ChangeLogDao
import it.tratto.notes.core.database.ChangeLogEntity
import it.tratto.notes.core.database.NotebookDao
import it.tratto.notes.core.database.NotebookEntity
import it.tratto.notes.core.database.PageDao
import it.tratto.notes.core.database.PageEntity
import it.tratto.notes.core.database.TransactionDao
import it.tratto.notes.core.model.HybridClock
import it.tratto.notes.core.model.Notebook
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class OfflineNotebookRepository @Inject constructor(
    private val notebooks: NotebookDao,
    private val pages: PageDao,
    private val changeLog: ChangeLogDao,
    private val tx: TransactionDao,
    private val clock: HybridClock,
) : NotebookRepository {

    override fun observeNotebooks(): Flow<List<Notebook>> = notebooks.observeActive().map { rows -> rows.map { it.toModel() } }

    override fun observeTrash(): Flow<List<Notebook>> = notebooks.observeTrashed().map { rows -> rows.map { it.toModel() } }

    override fun observeTitle(id: NotebookId): Flow<String?> =
        notebooks.observe(id.value.toString()).map { it?.title }.distinctUntilChanged()

    override suspend fun create(title: String, coverArgb: Int): NotebookId {
        val id = NotebookId.new()
        val hlc = clock.now()
        val wallMillis = HybridClock.millisOf(hlc)
        val page = Page(PageId.new(), PageBackground.LINED)
        tx.inTransaction {
            val order = (notebooks.maxSortOrder() ?: 0.0) + 1.0
            notebooks.upsert(NotebookEntity(id.key, title, coverArgb, order, wallMillis, hlc))
            pages.upsert(page.toEntity(id.key, sortOrder = 1.0, createdAt = wallMillis, hlc = hlc))
            changeLog.insert(listOf(change(NOTEBOOK, id.key, hlc), change(PAGE, page.id.key, hlc)))
        }
        return id
    }

    override suspend fun rename(id: NotebookId, title: String) = update(id) { it.copy(title = title) }

    override suspend fun setCover(id: NotebookId, coverArgb: Int) = update(id) { it.copy(coverArgb = coverArgb) }

    override suspend fun move(id: NotebookId, delta: Int) {
        tx.inTransaction {
            val list = notebooks.active()
            val from = list.indexOfFirst { it.id == id.key }
            val to = from + delta
            if (from < 0 || to !in list.indices) return@inTransaction
            val hlc = clock.now()
            val a = list[from]
            val b = list[to]
            notebooks.upsert(a.copy(sortOrder = b.sortOrder, updatedAt = hlc))
            notebooks.upsert(b.copy(sortOrder = a.sortOrder, updatedAt = hlc))
            changeLog.insert(listOf(change(NOTEBOOK, a.id, hlc), change(NOTEBOOK, b.id, hlc)))
        }
    }

    override suspend fun moveToTrash(id: NotebookId) = update(id) { it.copy(deletedAt = clock.now()) }

    override suspend fun restore(id: NotebookId) = update(id) { it.copy(deletedAt = null) }

    override suspend fun deleteForever(id: NotebookId) {
        tx.inTransaction {
            notebooks.deleteForever(id.key) // pages and strokes cascade
            changeLog.insert(listOf(change(NOTEBOOK_PURGED, id.key, clock.now())))
        }
    }

    override suspend fun emptyTrash() {
        tx.inTransaction {
            notebooks.trashedIds().forEach { id ->
                notebooks.deleteForever(id)
                changeLog.insert(listOf(change(NOTEBOOK_PURGED, id, clock.now())))
            }
        }
    }

    private suspend fun update(id: NotebookId, transform: (NotebookEntity) -> NotebookEntity) {
        tx.inTransaction {
            val current = notebooks.get(id.key) ?: return@inTransaction
            val hlc = clock.now()
            notebooks.upsert(transform(current).copy(updatedAt = hlc))
            changeLog.insert(listOf(change(NOTEBOOK, id.key, hlc)))
        }
    }
}

internal const val NOTEBOOK = "notebook"
internal const val NOTEBOOK_PURGED = "notebook_purged"
internal const val PAGE = "page"
internal const val STROKE = "stroke"
internal const val TEXT_BOX = "text_box"

internal fun change(entity: String, id: String, hlc: Long) = ChangeLogEntity(entity = entity, entityId = id, hlc = hlc)

internal val NotebookId.key: String get() = value.toString()
internal val PageId.key: String get() = value.toString()

internal fun Page.toEntity(notebookId: String, sortOrder: Double, createdAt: Long, hlc: Long) = PageEntity(
    id = id.key,
    notebookId = notebookId,
    sortOrder = sortOrder,
    background = background.name,
    width = width,
    height = height,
    createdAt = createdAt,
    updatedAt = hlc,
)
