package it.tratto.notes.core.sync

import it.tratto.notes.core.database.ChangeLogDao
import it.tratto.notes.core.database.MetaDao
import it.tratto.notes.core.database.MetaEntity
import it.tratto.notes.core.database.NotebookDao
import it.tratto.notes.core.database.NotebookEntity
import it.tratto.notes.core.database.PageDao
import it.tratto.notes.core.database.PageEntity
import it.tratto.notes.core.database.StrokeDao
import it.tratto.notes.core.database.StrokeEntity
import it.tratto.notes.core.database.TextBoxDao
import it.tratto.notes.core.database.TextBoxEntity
import it.tratto.notes.core.database.TransactionDao
import it.tratto.notes.core.model.HybridClock
import java.util.UUID
import javax.inject.Inject

/**
 * [SyncStore] on the Room database. Remote rows are written straight through the DAOs, never through the
 * repositories, so they do not go back into the outbox.
 */
internal class RoomSyncStore @Inject constructor(
    private val notebooks: NotebookDao,
    private val pages: PageDao,
    private val strokes: StrokeDao,
    private val textBoxes: TextBoxDao,
    private val changeLog: ChangeLogDao,
    private val meta: MetaDao,
    private val tx: TransactionDao,
    private val clock: HybridClock,
) : SyncStore {

    override suspend fun deviceId(): String = meta.get(KEY_DEVICE) ?: UUID.randomUUID().toString().also { meta.put(MetaEntity(KEY_DEVICE, it)) }

    override suspend fun changesSince(after: Long?): Pair<List<SyncRecord>, Long> = tx.inTransaction {
        val upTo = changeLog.maxSeq() ?: 0L
        if (after == null) {
            val all = notebooks.all().map { it.record() } + pages.all().map { it.record() } +
                textBoxes.all().map { it.record() } + strokes.all().map { it.record() }
            return@inTransaction all to upTo
        }
        val changes = changeLog.since(after).filter { it.seq <= upTo }
        val records = changes.distinctBy { it.entity to it.entityId }.mapNotNull { change ->
            when (change.entity) {
                NOTEBOOK -> notebooks.get(change.entityId)?.record()
                PAGE -> pages.get(change.entityId)?.record()
                STROKE -> strokes.get(change.entityId)?.record()
                TEXT_BOX -> textBoxes.get(change.entityId)?.record()
                NOTEBOOK_PURGED -> SyncRecord.Purge(change.entityId, change.hlc)
                else -> null
            }
        }
        records to upTo
    }

    override suspend fun pushedUpTo(): Long? = meta.get(KEY_PUSHED)?.toLongOrNull()

    override suspend fun setPushedUpTo(seq: Long) = meta.put(MetaEntity(KEY_PUSHED, seq.toString()))

    override suspend fun lastSeen(device: String): String? = meta.get(KEY_SEEN + device)

    override suspend fun setLastSeen(device: String, file: String) = meta.put(MetaEntity(KEY_SEEN + device, file))

    override suspend fun apply(records: List<SyncRecord>): ApplyResult = tx.inTransaction {
        var changed = 0
        val orphans = HashSet<SyncRecord>()
        for (record in records) {
            clock.receive(record.updatedAt)
            when (applyOne(record)) {
                Outcome.CHANGED -> changed++
                Outcome.ORPHAN -> orphans += record
                Outcome.KEPT -> Unit
            }
        }
        ApplyResult(changed, orphans)
    }

    private enum class Outcome { CHANGED, KEPT, ORPHAN }

    /** Newest wins; equal versions are the same change seen twice. */
    private suspend fun applyOne(r: SyncRecord): Outcome = when (r) {
        is SyncRecord.Notebook -> upsertIfNewer(notebooks.get(r.id)?.updatedAt, r) { notebooks.upsert(r.entity()) }
        is SyncRecord.Page -> if (notebooks.get(r.notebookId) == null) Outcome.ORPHAN else upsertIfNewer(pages.get(r.id)?.updatedAt, r) { pages.upsert(r.entity()) }
        is SyncRecord.TextBox -> if (pages.get(r.pageId) == null) Outcome.ORPHAN else upsertIfNewer(textBoxes.get(r.id)?.updatedAt, r) { textBoxes.upsert(r.entity()) }
        is SyncRecord.Stroke -> if (pages.get(r.pageId) == null) Outcome.ORPHAN else upsertIfNewer(strokes.get(r.id)?.updatedAt, r) { strokes.upsert(r.entity()) }
        is SyncRecord.Purge -> {
            val local = notebooks.get(r.id)
            if (local != null && local.updatedAt <= r.updatedAt) {
                notebooks.deleteForever(r.id)
                Outcome.CHANGED
            } else {
                Outcome.KEPT
            }
        }
    }

    private suspend fun upsertIfNewer(local: Long?, r: SyncRecord, write: suspend () -> Unit): Outcome {
        if (local != null && local >= r.updatedAt) return Outcome.KEPT
        write()
        return Outcome.CHANGED
    }

    private fun NotebookEntity.record() = SyncRecord.Notebook(id, title, coverArgb, sortOrder, createdAt, updatedAt, deletedAt)
    private fun PageEntity.record() = SyncRecord.Page(id, notebookId, sortOrder, background, width, height, createdAt, updatedAt, deletedAt)
    private fun StrokeEntity.record() =
        SyncRecord.Stroke(id, pageId, tool, colorArgb, size, z, minX, minY, maxX, maxY, points, createdAt, updatedAt, deletedAt)
    private fun TextBoxEntity.record() = SyncRecord.TextBox(id, pageId, x, y, width, text, fontSize, updatedAt, deletedAt, doubts, sourceStrokes)

    private fun SyncRecord.Notebook.entity() = NotebookEntity(id, title, coverArgb, sortOrder, createdAt, updatedAt, deletedAt)
    private fun SyncRecord.Page.entity() = PageEntity(id, notebookId, sortOrder, background, width, height, createdAt, updatedAt, deletedAt)
    private fun SyncRecord.Stroke.entity() =
        StrokeEntity(id, pageId, tool, colorArgb, size, z, minX, minY, maxX, maxY, points, createdAt, updatedAt, deletedAt)
    private fun SyncRecord.TextBox.entity() = TextBoxEntity(id, pageId, x, y, width, text, fontSize, updatedAt, deletedAt, doubts, sourceStrokes)

    private companion object {
        const val KEY_DEVICE = "sync_device_id"
        const val KEY_PUSHED = "sync_pushed_up_to"
        const val KEY_SEEN = "sync_seen_"

        // Outbox entity names, as written by core:data.
        const val NOTEBOOK = "notebook"
        const val NOTEBOOK_PURGED = "notebook_purged"
        const val PAGE = "page"
        const val STROKE = "stroke"
        const val TEXT_BOX = "text_box"
    }
}
