package it.tratto.notes.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The sync file changed in the cloud while this device was syncing: sync again from the new version. */
class ArchiveChanged : java.io.IOException("sync file changed meanwhile")

/**
 * The notebook folders (open format) inside one zip file, picked like a backup file: works with every cloud app
 * that offers files in the system picker (Google Drive, DS file, Synology Drive, OneDrive…), also those that do
 * not offer folders. [readFile]/[writeFile] reach the file; changes stay in memory until [commit], which first
 * checks that nobody replaced the file meanwhile. On a computer the zip opens as a normal folder.
 */
class ArchiveTransport(private val readFile: () -> ByteArray, private val writeFile: (ByteArray) -> Unit) : SyncTransport {
    private val loaded: ByteArray = readFile()
    private val entries: MutableMap<String, ByteArray> = unzip(loaded)
    private var dirty = false

    override fun list(dir: String): List<RemoteFile> {
        val prefix = dir.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val children = LinkedHashMap<String, RemoteFile>()
        entries.forEach { (path, bytes) ->
            if (!path.startsWith(prefix)) return@forEach
            val rest = path.removePrefix(prefix)
            val name = rest.substringBefore('/')
            children[name] = if ('/' in rest) RemoteFile(name, 0, 0, isDirectory = true) else RemoteFile(name, bytes.size.toLong(), 0, isDirectory = false)
        }
        return children.values.toList()
    }

    override fun read(path: String): ByteArray? = entries[path.trim('/')]

    override fun write(path: String, bytes: ByteArray) {
        val key = path.trim('/')
        if (entries[key]?.contentEquals(bytes) == true) return
        entries[key] = bytes
        dirty = true
    }

    override fun delete(path: String) {
        val key = path.trim('/')
        dirty = entries.keys.removeAll { it == key || it.startsWith("$key/") } || dirty
    }

    /** Writes the file when something changed; [ArchiveChanged] when another device replaced it meanwhile. */
    fun commit() {
        if (!dirty) return
        if (!readFile().sha256().contentEquals(loaded.sha256())) throw ArchiveChanged()
        writeFile(zip(entries))
        dirty = false
    }

    private companion object {
        const val MAX_BYTES = 512L * 1024 * 1024

        fun ByteArray.sha256(): ByteArray = MessageDigest.getInstance("SHA-256").digest(this)

        /** Files of the zip; folders are implied by the paths. An empty file is an empty archive (just created). */
        fun unzip(bytes: ByteArray): MutableMap<String, ByteArray> {
            val out = sortedMapOf<String, ByteArray>()
            if (bytes.isEmpty()) return out
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trim('/')
                    if (entry.isDirectory || name.isEmpty() || name.split('/').any { it == ".." }) continue
                    val data = zip.readBytes()
                    total += data.size
                    if (total > MAX_BYTES) throw TransportException("sync file too large")
                    out[name] = data
                }
            }
            if (out.isEmpty()) throw TransportException("not a Tratto sync file (zip)")
            return out
        }

        fun zip(entries: Map<String, ByteArray>): ByteArray {
            val buffer = ByteArrayOutputStream()
            ZipOutputStream(buffer).use { zip ->
                entries.toSortedMap().forEach { (name, data) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                    zip.closeEntry()
                }
            }
            return buffer.toByteArray()
        }
    }
}

/** Base saves held back until the archive is written, so a failed write never counts as agreed. */
internal class StagedBaseStore(private val store: BaseStore) : BaseStore {
    private val saved = HashMap<String, BaseNotebook>()
    private val deleted = HashSet<String>()

    override fun ids(): Set<String> = (store.ids() - deleted) + saved.keys
    override fun load(id: String): BaseNotebook? = saved[id] ?: if (id in deleted) null else store.load(id)
    override fun save(id: String, base: BaseNotebook) {
        deleted -= id
        saved[id] = base
    }
    override fun delete(id: String) {
        saved -= id
        deleted += id
    }

    fun apply() {
        deleted.forEach(store::delete)
        saved.forEach(store::save)
    }
}
