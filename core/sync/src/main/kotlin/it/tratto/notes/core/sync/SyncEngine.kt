package it.tratto.notes.core.sync

import java.io.IOException

/** The local side of sync: this device's data and what it remembers about the remote. */
interface SyncStore {
    /** This device's id (stable, generated on first use). */
    suspend fun deviceId(): String

    /**
     * Rows changed since outbox position [after] (null: everything, for the first sync of a library), with the
     * outbox position they reach.
     */
    suspend fun changesSince(after: Long?): Pair<List<SyncRecord>, Long>

    suspend fun pushedUpTo(): Long?
    suspend fun setPushedUpTo(seq: Long)

    /** The last log file of [device] applied here. */
    suspend fun lastSeen(device: String): String?
    suspend fun setLastSeen(device: String, file: String)

    /**
     * Applies rows from other devices in the given order, newest version winning, without writing them to the
     * outbox (they are not this device's changes). Returns how many changed something here, and the rows whose
     * notebook or page is not here (yet).
     */
    suspend fun apply(records: List<SyncRecord>): ApplyResult
}

data class ApplyResult(val changed: Int, val orphans: Set<SyncRecord>)

/** What one sync did; [unreadable] = log files skipped because they were damaged or from a newer app. */
data class SyncReport(val sent: Int, val received: Int, val devices: Int, val unreadable: List<String> = emptyList())

/**
 * File-based sync (docs/SYNC.md). Each device only ever adds files to its own folder `devices/<id>/log/`, named by
 * its outbox position, so storages without locks (cloud folders, WebDAV) never see two writers on one file, and
 * a slow listing only delays changes. The new logs of all other devices are merged together, parents first,
 * newest version winning, and remembered per device so each file is applied once. Merging is idempotent and does
 * not depend on the order files arrive in, so reading a file again is always safe.
 */
class SyncEngine(private val store: SyncStore, private val transport: SyncTransport) {

    suspend fun sync(): SyncReport {
        val me = store.deviceId()
        val sent = push(me)
        return pull(me).copy(sent = sent)
    }

    private suspend fun push(me: String): Int {
        val after = store.pushedUpTo()
        val (records, upTo) = store.changesSince(after)
        if (records.isEmpty()) {
            if (after == null) store.setPushedUpTo(upTo)
            return 0
        }
        transport.write("$DEVICES/$me/$LOG/${fileName(upTo)}", SyncLogCodec.encode(me, records))
        store.setPushedUpTo(upTo)
        return records.size
    }

    private class DeviceLogs(val device: String, val files: List<String>, val records: List<SyncRecord>)

    private suspend fun pull(me: String): SyncReport {
        val others = transport.list(DEVICES).filter { it.isDirectory && it.name != me }.map { it.name }
        val unreadable = mutableListOf<String>()
        val logs = others.mapNotNull { device -> readNewLogs(device, unreadable) }
        if (logs.isEmpty()) return SyncReport(0, 0, others.size, unreadable)
        val all = logs.flatMap { it.records }.sortedBy { it.applyOrder() } // stable: per device, file order is kept
        val result = store.apply(all)
        for (log in logs) {
            // A device with rows waiting for their notebook or page is read again from its first new file next time.
            if (log.records.none { it in result.orphans }) store.setLastSeen(log.device, log.files.last())
        }
        return SyncReport(0, result.changed, others.size, unreadable)
    }

    /** The files of [device] not applied yet, in order, stopping at the first one not readable yet. */
    private suspend fun readNewLogs(device: String, unreadable: MutableList<String>): DeviceLogs? {
        val seen = store.lastSeen(device)
        val names = transport.list("$DEVICES/$device/$LOG").map { it.name }
            .filter { it.endsWith(EXTENSION) && (seen == null || it > seen) }
            .sorted()
        val files = mutableListOf<String>()
        val records = mutableListOf<SyncRecord>()
        for (name in names) {
            val bytes = transport.read("$DEVICES/$device/$LOG/$name") ?: break // listed but still uploading
            try {
                records += SyncLogCodec.decode(bytes).second
            } catch (e: IOException) {
                unreadable += "$device/$name: ${e.message}"
                break
            }
            files += name
        }
        return if (files.isEmpty()) null else DeviceLogs(device, files, records)
    }

    companion object {
        const val DEVICES = "devices"
        const val LOG = "log"
        const val EXTENSION = ".trlog"

        /** Zero-padded so that names sort like the outbox positions they carry. */
        fun fileName(seq: Long): String = seq.toString().padStart(20, '0') + EXTENSION
    }
}
