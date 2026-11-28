package it.tratto.notes.core.sync

import it.tratto.notes.core.format.Library
import it.tratto.notes.core.format.NotebookJson
import it.tratto.notes.core.format.NotebookMeta
import it.tratto.notes.core.format.NotebookState
import it.tratto.notes.core.format.PageEntry
import it.tratto.notes.core.format.PageState
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A cloud folder in memory (paths "folder/file"). */
class MemoryTransport : SyncTransport {
    val files = sortedMapOf<String, ByteArray>()
    private var clock = 1L
    private val modified = HashMap<String, Long>()

    override fun list(dir: String): List<RemoteFile> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
            .map { rest -> rest.substringBefore('/') to rest.contains('/') }.distinct()
            .map { (name, isDir) -> RemoteFile(name, files["$prefix$name"]?.size?.toLong() ?: 0, modified["$prefix$name"] ?: 0, isDir) }
    }

    override fun read(path: String) = files[path]
    override fun write(path: String, bytes: ByteArray) {
        files[path] = bytes
        modified[path] = clock++
    }
    override fun delete(path: String) { files.keys.removeIf { it == path || it.startsWith("$path/") } }
    fun text(path: String) = files[path]?.decodeToString()
}

class MemoryLibrary : Library {
    val notebooks = linkedMapOf<String, NotebookState>()
    override suspend fun notebooks() = notebooks.values.toList()
    override suspend fun save(state: NotebookState) { notebooks[state.id] = state }
    override suspend fun delete(notebookId: String) { notebooks.remove(notebookId) }
}

class MemoryBases : BaseStore {
    private val map = HashMap<String, BaseNotebook>()
    override fun ids() = map.keys.toSet()
    override fun load(id: String) = map[id]
    override fun save(id: String, base: BaseNotebook) { map[id] = base }
    override fun delete(id: String) { map.remove(id) }
}

class FolderSyncTest {
    private val cloud = MemoryTransport()

    private inner class Device {
        val library = MemoryLibrary()
        private val bases = MemoryBases()
        suspend fun sync() = FolderSync(library, cloud, bases).sync()
    }

    private val tablet = Device()
    private val phone = Device()
    private val notebookId = UUID.randomUUID().toString()
    private val pageId = UUID.randomUUID().toString()
    private val file = NotebookJson.pageFile(pageId)

    private fun stroke(x: Float) = Stroke(StrokeId.new(), PageId(UUID.fromString(pageId)), ToolType.BALLPOINT, 0xFF1A1A1A.toInt(), 3f,
        StrokePoints(floatArrayOf(x, x + 10), floatArrayOf(100f, 110f), longArrayOf(0, 8), floatArrayOf(0.5f, 0.6f)), 1L, x.toDouble())

    private fun notebook(title: String, strokes: List<Stroke>, boxes: List<TextBox> = emptyList()) = NotebookState(
        NotebookMeta(id = notebookId, title = title, pages = listOf(PageEntry(pageId, file))),
        mapOf(file to PageState(strokes, boxes)),
    )

    private fun Device.page() = library.notebooks.getValue(notebookId).pages.getValue(file)

    @Test
    fun writtenOnTheTablet_appearsOnThePhone_asOpenFiles() = runTest {
        tablet.library.save(notebook("Riunione", listOf(stroke(10f))))
        tablet.sync()
        assertTrue(cloud.text("Riunione/notebook.json")!!.contains("\"title\": \"Riunione\""))
        assertTrue(cloud.text("Riunione/$file.svg")!!.contains("<path"))
        phone.sync()
        assertEquals(1, phone.page().strokes.size)
    }

    @Test
    fun bothDevicesWrite_strokesAreAdded_erasingIsRespected() = runTest {
        val shared = stroke(10f)
        tablet.library.save(notebook("Riunione", listOf(shared)))
        tablet.sync(); phone.sync()

        tablet.library.save(notebook("Riunione", listOf(shared, stroke(50f))))
        phone.library.save(notebook("Riunione", listOf(stroke(90f)))) // erased the shared one, wrote another
        tablet.sync(); phone.sync(); tablet.sync()

        val xs = { d: Device -> d.page().strokes.map { it.points.xs.first() }.toSet() }
        assertEquals(setOf(50f, 90f), xs(tablet))
        assertEquals(xs(tablet), xs(phone))
    }

    @Test
    fun textEditedOnThePc_comesBackIntoTratto() = runTest {
        val box = TextBox(TextBoxId.new(), PageId(UUID.fromString(pageId)), 120f, 200f, 640f, "riunione lunedì")
        tablet.library.save(notebook("Riunione", emptyList(), listOf(box)))
        tablet.sync()
        val md = cloud.text("Riunione/$file.md")!!
        cloud.write("Riunione/$file.md", md.replace("riunione lunedì", "riunione martedì").toByteArray())
        tablet.sync()
        assertEquals("riunione martedì", tablet.page().boxes.single().text)
        assertEquals(0, tablet.sync().let { it.uploaded + it.downloaded + it.merged }) // settled
    }

    @Test
    fun notebookMadeByHandOnThePc_becomesANotebook() = runTest {
        cloud.write("Spesa/lista.md", "latte\npane".toByteArray())
        tablet.sync()
        val made = tablet.library.notebooks.values.single()
        assertEquals("Spesa", made.meta.title)
        assertEquals("latte\npane", made.pages.values.single().boxes.single().text)
        assertTrue(cloud.text("Spesa/notebook.json")!!.contains(made.id)) // written back in the full format
        phone.sync()
        assertEquals(made.id, phone.library.notebooks.values.single().id)
    }

    @Test
    fun renamingMovesTheFolder_deletingDeletesEverywhere() = runTest {
        tablet.library.save(notebook("Riunione", listOf(stroke(10f))))
        tablet.sync(); phone.sync()
        tablet.library.save(notebook("Riunione lunedì", listOf(stroke(10f)).let { tablet.page().strokes }))
        tablet.sync()
        assertTrue(cloud.files.keys.none { it.startsWith("Riunione/") })
        assertTrue(cloud.files.keys.any { it.startsWith("Riunione lunedì/") })
        phone.sync()
        assertEquals("Riunione lunedì", phone.library.notebooks.getValue(notebookId).meta.title)

        phone.library.delete(notebookId)
        phone.sync(); tablet.sync()
        assertTrue(cloud.files.isEmpty())
        assertTrue(tablet.library.notebooks.isEmpty())
    }
}
