package it.tratto.notes.core.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileNotFoundException

/**
 * A folder of a cloud or NAS app (Google Drive, Dropbox, OneDrive, Synology Drive, Nextcloud…) picked with
 * ACTION_OPEN_DOCUMENT_TREE, through DocumentsContract only (no vendor SDK). The app keeps the permission across
 * restarts with takePersistableUriPermission.
 */
class SafFolderTransport(private val resolver: ContentResolver, private val tree: Uri) : SyncTransport {
    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    override fun list(dir: String): List<RemoteFile> {
        val id = resolve(dir, create = false) ?: return emptyList()
        return children(id).map { it.file }
    }

    override fun read(path: String): ByteArray? {
        val id = resolve(path, create = false) ?: return null
        return guard("read $path") {
            resolver.openInputStream(uriOf(id))?.use { it.readBytes() } ?: throw TransportException("no stream for $path")
        }
    }

    override fun write(path: String, bytes: ByteArray) {
        val parent = resolve(path.substringBeforeLast('/', ""), create = true) ?: throw TransportException("cannot create folder for $path")
        val name = path.substringAfterLast('/')
        val existing = children(parent).firstOrNull { it.file.name == name && !it.file.isDirectory }
        val id = existing?.id ?: create(parent, name, MIME_BINARY)
        guard("write $path") {
            val out = try {
                resolver.openOutputStream(uriOf(id), "wt")
            } catch (e: IllegalArgumentException) {
                resolver.openOutputStream(uriOf(id), "w") // some providers do not know the truncate mode
            } catch (e: FileNotFoundException) {
                resolver.openOutputStream(uriOf(id), "w")
            }
            out?.use { it.write(bytes) } ?: throw TransportException("no stream for $path")
        }
    }

    override fun delete(path: String) {
        val id = resolve(path, create = false) ?: return
        guard("delete $path") { DocumentsContract.deleteDocument(resolver, uriOf(id)) }
    }

    /** The document id at [path], creating missing folders when [create]; null when missing. */
    private fun resolve(path: String, create: Boolean): String? {
        var id = rootId
        for (segment in path.split('/').filter { it.isNotEmpty() }) {
            id = children(id).firstOrNull { it.file.name == segment }?.id
                ?: if (create) create(id, segment, Document.MIME_TYPE_DIR) else return null
        }
        return id
    }

    private fun create(parentId: String, name: String, mime: String): String = guard("create $name") {
        val uri = DocumentsContract.createDocument(resolver, uriOf(parentId), mime, name) ?: throw TransportException("cannot create $name")
        DocumentsContract.getDocumentId(uri)
    }

    private class Child(val id: String, val file: RemoteFile)

    private fun children(parentId: String): List<Child> = guard("list") {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        resolver.query(uri, COLUMNS, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Child(c.getString(0), RemoteFile(c.getString(1), if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4), c.getString(2) == Document.MIME_TYPE_DIR)))
                }
            }
        } ?: throw TransportException("folder not readable")
    }

    private fun uriOf(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private inline fun <T> guard(what: String, block: () -> T): T = try {
        block()
    } catch (e: TransportException) {
        throw e
    } catch (e: Exception) {
        throw TransportException("$what: ${e.javaClass.simpleName} ${e.message.orEmpty()}", e)
    }

    private companion object {
        const val MIME_BINARY = "application/octet-stream"
        val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    }
}
