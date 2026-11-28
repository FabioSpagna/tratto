package it.tratto.notes.core.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A shared folder in memory. */
class MemoryTransport : SyncTransport {
    val files = sortedMapOf<String, ByteArray>()

    override fun list(dir: String): List<RemoteFile> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix).substringBefore('/') to it.removePrefix(prefix).contains('/') }
            .distinct().map { (name, isDir) -> RemoteFile(name, 0, 0, isDir) }
    }

    override fun read(path: String) = files[path]
    override fun write(path: String, bytes: ByteArray) { files[path] = bytes }
    override fun delete(path: String) { files.keys.removeIf { it == path || it.startsWith("$path/") } }
}

/** A device's database in memory: rows by id, an outbox, newest-wins merge, rows need their parent. */
class MemoryStore(private val id: String) : SyncStore {
    val rows = linkedMapOf<String, SyncRecord>()
    private val outbox = mutableListOf<String>()
    private val meta = mutableMapOf<String, String>()
    private var clock = 0L

    fun edit(record: SyncRecord) {
        rows[record.id] = record
        outbox += record.id
    }

    fun nextHlc() = ++clock

    override suspend fun deviceId() = id
    override suspend fun changesSince(after: Long?): Pair<List<SyncRecord>, Long> {
        val upTo = outbox.size.toLong()
        if (after == null) return rows.values.toList() to upTo
        return outbox.drop(after.toInt()).distinct().mapNotNull { rows[it] } to upTo
    }
    override suspend fun pushedUpTo() = meta["pushed"]?.toLong()
    override suspend fun setPushedUpTo(seq: Long) { meta["pushed"] = seq.toString() }
    override suspend fun lastSeen(device: String) = meta["seen$device"]
    override suspend fun setLastSeen(device: String, file: String) { meta["seen$device"] = file }

    override suspend fun apply(records: List<SyncRecord>): ApplyResult {
        var changed = 0
        val orphans = HashSet<SyncRecord>()
        for (r in records) {
            clock = maxOf(clock, r.updatedAt)
            val parent = when (r) {
                is SyncRecord.Page -> r.notebookId
                is SyncRecord.Stroke -> r.pageId
                is SyncRecord.TextBox -> r.pageId
                else -> null
            }
            if (parent != null && parent !in rows) { orphans += r; continue }
            val local = rows[r.id]
            if (local == null || local.updatedAt < r.updatedAt) { rows[r.id] = r; changed++ }
        }
        return ApplyResult(changed, orphans)
    }
}

class SyncEngineTest {
    private val folder = MemoryTransport()
    private val a = MemoryStore("A")
    private val b = MemoryStore("B")

    private fun notebook(store: MemoryStore, id: String, title: String) =
        SyncRecord.Notebook(id, title, 0, 1.0, 0L, store.nextHlc(), null).also(store::edit)

    private fun page(store: MemoryStore, id: String, notebook: String) =
        SyncRecord.Page(id, notebook, 1.0, "LINED", 1000f, 1414f, 0L, store.nextHlc(), null).also(store::edit)

    private fun stroke(store: MemoryStore, id: String, page: String, deletedAt: Long? = null) =
        SyncRecord.Stroke(id, page, "BALLPOINT", 0, 2f, 1.0, 0f, 0f, 1f, 1f, byteArrayOf(1, 2, 3), 0L, store.nextHlc(), deletedAt).also(store::edit)

    private suspend fun sync(store: MemoryStore) = SyncEngine(store, folder).sync()

    @Test
    fun twoDevices_endUpWithTheSameNotes() = runTest {
        notebook(a, "n1", "Riunione"); page(a, "p1", "n1"); stroke(a, "s1", "p1")
        sync(a)
        sync(b)
        assertEquals(a.rows.keys, b.rows.keys)

        stroke(b, "s2", "p1")
        sync(b)
        val report = sync(a)
        assertEquals(1, report.received)
        assertTrue("s2" in a.rows)
    }

    @Test
    fun newestTitleWins_andSyncingTwiceChangesNothing() = runTest {
        notebook(a, "n1", "Old"); sync(a); sync(b)
        notebook(a, "n1", "From A")
        repeat(5) { b.nextHlc() }
        notebook(b, "n1", "From B") // edited later (higher HLC)
        sync(a); sync(b); sync(a)
        assertEquals("From B", (a.rows["n1"] as SyncRecord.Notebook).title)
        assertEquals("From B", (b.rows["n1"] as SyncRecord.Notebook).title)
        assertEquals(0, sync(a).received)
        assertEquals(0, sync(b).received)
    }

    @Test
    fun deletionsTravelAsTombstones() = runTest {
        notebook(a, "n1", "N"); page(a, "p1", "n1"); stroke(a, "s1", "p1")
        sync(a); sync(b)
        stroke(b, "s1", "p1", deletedAt = 99L)
        sync(b); sync(a)
        assertEquals(99L, (a.rows["s1"] as SyncRecord.Stroke).deletedAt)
    }

    @Test
    fun rowsWaitingForTheirPage_areReadAgainLater() = runTest {
        // C writes on a page whose notebook only B has sent so far, and A hears from C first.
        val c = MemoryStore("C")
        notebook(b, "n1", "N"); page(b, "p1", "n1")
        sync(b); sync(c)
        stroke(c, "s1", "p1")
        sync(c)
        folder.files.keys.removeIf { it.startsWith("devices/B/") } // B's log not visible to A yet
        sync(a)
        assertNull(a.rows["s1"])
        notebook(b, "n1", "N"); page(b, "p1", "n1")
        sync(b) // B's log is back
        sync(a)
        assertTrue("s1" in a.rows)
    }

    @Test
    fun logCodec_roundTrip_andRejectsOtherFiles() {
        val records = listOf(
            SyncRecord.Notebook("n", "Titolo è", 1, 2.0, 3, 4, null),
            SyncRecord.TextBox("t", "p", 1f, 2f, 3f, "x".repeat(70_000), 24f, 5, 6, "a\tb", "s1,s2"),
            SyncRecord.Purge("n2", 7),
        )
        val (device, decoded) = SyncLogCodec.decode(SyncLogCodec.encode("A", records))
        assertEquals("A", device)
        assertEquals(records, decoded)
        assertTrue(runCatching { SyncLogCodec.decode("hello".toByteArray()) }.isFailure)
    }
}
