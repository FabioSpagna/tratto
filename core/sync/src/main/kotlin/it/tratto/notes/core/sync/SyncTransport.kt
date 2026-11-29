package it.tratto.notes.core.sync

import java.io.IOException

/** A file in the remote sync folder. */
data class RemoteFile(val name: String, val size: Long, val modifiedMillis: Long, val isDirectory: Boolean)

/** The remote side cannot be reached or refused the operation (no network, permission revoked, quota…). */
class TransportException(message: String, cause: Throwable? = null, val httpCode: Int? = null) : IOException(message, cause)

/**
 * Where sync files live (docs/SYNC.md): a folder of a cloud app chosen with the system picker, later WebDAV.
 * Paths are relative to the chosen folder, '/'-separated. Every call may block: call off the main thread.
 */
interface SyncTransport {
    /** Children of [dir] ("" = the root); empty when it does not exist. */
    fun list(dir: String): List<RemoteFile>

    /** Contents of [path], or null when it does not exist. */
    fun read(path: String): ByteArray?

    /** Creates or replaces [path] (and its parent folders). */
    fun write(path: String, bytes: ByteArray)

    /** Deletes [path] (file or folder); nothing happens when it does not exist. */
    fun delete(path: String)
}
