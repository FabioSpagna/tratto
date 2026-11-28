package it.tratto.notes.core.format

import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import java.util.UUID

/**
 * Three-way merge of a notebook's files (docs/SYNC.md): [base] is the version both sides last agreed on,
 * [local] this device's, [remote] the cloud's. Changes from both sides are kept; deletions from either side are
 * respected unless the other side changed that very element. Pure and deterministic.
 */
object NotebookMerge {

    /** Strokes never change: the union, minus those deleted on either side since [base]. */
    fun strokes(base: List<Stroke>, local: List<Stroke>, remote: List<Stroke>): List<Stroke> {
        val baseIds = base.mapTo(HashSet()) { it.id }
        val localIds = local.mapTo(HashSet()) { it.id }
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val deleted = baseIds.filterTo(HashSet()) { it !in localIds || it !in remoteIds }
        return (local + remote.filter { it.id !in localIds }).filter { it.id !in deleted }.sortedBy { it.z }
    }

    /**
     * Text boxes by id: the side that changed a box wins; if both changed it differently, the local one stays and
     * the other is kept next to it (marked "⚠") so that nothing typed is lost. A box deleted on one side and
     * changed on the other is kept.
     */
    fun boxes(base: List<TextBox>, local: List<TextBox>, remote: List<TextBox>): List<TextBox> {
        val baseById = base.associateBy { it.id }
        val localById = local.associateBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val ids = LinkedHashSet<TextBoxId>().apply { addAll(localById.keys); addAll(remoteById.keys) }
        return ids.flatMap { id ->
            val b = baseById[id]
            val l = localById[id]
            val r = remoteById[id]
            when {
                l == null && r == null -> emptyList()
                l == null -> if (b != null && r == b) emptyList() else listOf(r!!) // deleted here, untouched there
                r == null -> if (b != null && l == b) emptyList() else listOf(l)
                l == r || r == b -> listOf(l)
                l == b -> listOf(r)
                else -> listOf(l, conflictCopy(r))
            }
        }
    }

    private fun conflictCopy(box: TextBox) = box.copy(
        id = TextBoxId(UUID.nameUUIDFromBytes("conflict/${box.id.value}/${box.text}".toByteArray())),
        y = box.y + box.fontSize * 2,
        text = "⚠ " + box.text,
    )

    /** Title and cover: the side that changed them; pages: both sides' additions and removals, remote order first. */
    fun meta(base: NotebookMeta?, local: NotebookMeta, remote: NotebookMeta): NotebookMeta {
        fun <T> pick(b: T?, l: T, r: T) = if (b != null && l == b) r else l
        val baseFiles = base?.pages?.mapTo(HashSet()) { it.file }.orEmpty()
        val localFiles = local.pages.associateBy { it.file }
        val remoteFiles = remote.pages.associateBy { it.file }
        val removed = baseFiles.filterTo(HashSet()) { it !in localFiles || it !in remoteFiles }
        val ordered = (remote.pages.map { it.file } + local.pages.map { it.file }).distinct().filter { it !in removed }
        // A page added on one side goes after the page it follows there.
        val withLocalOrder = ordered.sortedBy { file ->
            remote.pages.indexOfFirst { it.file == file }.takeIf { it >= 0 }?.toDouble()
                ?: (local.pages.indexOfFirst { it.file == file } - 0.5)
        }
        val basePages = base?.pages?.associateBy { it.file }.orEmpty()
        return local.copy(
            id = local.id ?: remote.id,
            title = pick(base?.title, local.title, remote.title),
            cover = pick(base?.cover, local.cover, remote.cover),
            pages = withLocalOrder.map { file ->
                val l = localFiles[file]
                val r = remoteFiles[file]
                when {
                    l == null -> r!!
                    r == null -> l
                    else -> pick(basePages[file], l, r)
                }
            },
        )
    }

    /** The strokes deleted on either side since [base] (to delete them in the database too). */
    fun deletedStrokes(base: List<Stroke>, merged: List<Stroke>): Set<StrokeId> {
        val kept = merged.mapTo(HashSet()) { it.id }
        return base.mapNotNullTo(HashSet()) { it.id.takeIf { id -> id !in kept } }
    }
}
