package it.tratto.notes.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * One synced row as it is now (docs/SYNC.md: state, not operations). [updatedAt] is the row's HLC: the newer one
 * wins, field by field being unnecessary since strokes never change and other rows are edited by one hand at a time.
 */
sealed interface SyncRecord {
    val id: String
    val updatedAt: Long

    data class Notebook(
        override val id: String, val title: String, val coverArgb: Int, val sortOrder: Double,
        val createdAt: Long, override val updatedAt: Long, val deletedAt: Long?,
    ) : SyncRecord

    data class Page(
        override val id: String, val notebookId: String, val sortOrder: Double, val background: String,
        val width: Float, val height: Float, val createdAt: Long, override val updatedAt: Long, val deletedAt: Long?,
    ) : SyncRecord

    data class Stroke(
        override val id: String, val pageId: String, val tool: String, val colorArgb: Int, val size: Float, val z: Double,
        val minX: Float, val minY: Float, val maxX: Float, val maxY: Float, val points: ByteArray,
        val createdAt: Long, override val updatedAt: Long, val deletedAt: Long?,
    ) : SyncRecord {
        override fun equals(other: Any?) = other is Stroke && id == other.id && updatedAt == other.updatedAt && deletedAt == other.deletedAt
        override fun hashCode() = id.hashCode()
    }

    data class TextBox(
        override val id: String, val pageId: String, val x: Float, val y: Float, val width: Float, val text: String,
        val fontSize: Float, override val updatedAt: Long, val deletedAt: Long?, val doubts: String, val sourceStrokes: String,
    ) : SyncRecord

    /** A notebook deleted for good (emptied from the trash): its rows go on every device. */
    data class Purge(override val id: String, override val updatedAt: Long) : SyncRecord
}

/** The order rows must be applied in so that parents exist before children. */
internal fun SyncRecord.applyOrder(): Int = when (this) {
    is SyncRecord.Notebook -> 0
    is SyncRecord.Page -> 1
    is SyncRecord.TextBox -> 2
    is SyncRecord.Stroke -> 3
    is SyncRecord.Purge -> 4
}

/**
 * A device's log file: "TRL" + format version, the writing device, then the records; gzip-compressed.
 * Versioned so that older apps refuse files from newer ones instead of misreading them.
 */
object SyncLogCodec {
    const val VERSION = 1
    private val MAGIC = byteArrayOf('T'.code.toByte(), 'R'.code.toByte(), 'L'.code.toByte())

    fun encode(deviceId: String, records: List<SyncRecord>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.write(MAGIC)
            out.writeByte(VERSION)
            out.writeUTF(deviceId)
            out.writeInt(records.size)
            records.forEach { out.writeRecord(it) }
        }
        return bytes.toByteArray()
    }

    /** The writing device and its records; throws [IOException] for a file that is not a log or is too new. */
    fun decode(bytes: ByteArray): Pair<String, List<SyncRecord>> =
        DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { input ->
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            if (!magic.contentEquals(MAGIC)) throw IOException("not a Tratto log")
            val version = input.readUnsignedByte()
            if (version > VERSION) throw IOException("log format $version is newer than $VERSION")
            val device = input.readUTF()
            val count = input.readInt()
            device to List(count) { input.readRecord() }
        }

    private fun DataOutputStream.writeRecord(r: SyncRecord) {
        when (r) {
            is SyncRecord.Notebook -> {
                writeByte(KIND_NOTEBOOK); writeUTF(r.id); writeUTF(r.title); writeInt(r.coverArgb); writeDouble(r.sortOrder)
                writeLong(r.createdAt); writeLong(r.updatedAt); writeNullable(r.deletedAt)
            }
            is SyncRecord.Page -> {
                writeByte(KIND_PAGE); writeUTF(r.id); writeUTF(r.notebookId); writeDouble(r.sortOrder); writeUTF(r.background)
                writeFloat(r.width); writeFloat(r.height); writeLong(r.createdAt); writeLong(r.updatedAt); writeNullable(r.deletedAt)
            }
            is SyncRecord.Stroke -> {
                writeByte(KIND_STROKE); writeUTF(r.id); writeUTF(r.pageId); writeUTF(r.tool); writeInt(r.colorArgb); writeFloat(r.size)
                writeDouble(r.z); writeFloat(r.minX); writeFloat(r.minY); writeFloat(r.maxX); writeFloat(r.maxY)
                writeInt(r.points.size); write(r.points)
                writeLong(r.createdAt); writeLong(r.updatedAt); writeNullable(r.deletedAt)
            }
            is SyncRecord.TextBox -> {
                writeByte(KIND_TEXT_BOX); writeUTF(r.id); writeUTF(r.pageId); writeFloat(r.x); writeFloat(r.y); writeFloat(r.width)
                writeLongString(r.text); writeFloat(r.fontSize); writeLong(r.updatedAt); writeNullable(r.deletedAt)
                writeLongString(r.doubts); writeLongString(r.sourceStrokes)
            }
            is SyncRecord.Purge -> {
                writeByte(KIND_PURGE); writeUTF(r.id); writeLong(r.updatedAt)
            }
        }
    }

    private fun DataInputStream.readRecord(): SyncRecord = when (val kind = readUnsignedByte()) {
        KIND_NOTEBOOK -> SyncRecord.Notebook(readUTF(), readUTF(), readInt(), readDouble(), readLong(), readLong(), readNullable())
        KIND_PAGE -> SyncRecord.Page(readUTF(), readUTF(), readDouble(), readUTF(), readFloat(), readFloat(), readLong(), readLong(), readNullable())
        KIND_STROKE -> SyncRecord.Stroke(
            readUTF(), readUTF(), readUTF(), readInt(), readFloat(), readDouble(), readFloat(), readFloat(), readFloat(), readFloat(),
            ByteArray(readInt()).also(::readFully), readLong(), readLong(), readNullable(),
        )
        KIND_TEXT_BOX -> SyncRecord.TextBox(
            readUTF(), readUTF(), readFloat(), readFloat(), readFloat(), readLongString(), readFloat(), readLong(), readNullable(),
            readLongString(), readLongString(),
        )
        KIND_PURGE -> SyncRecord.Purge(readUTF(), readLong())
        else -> throw IOException("unknown record kind $kind")
    }

    private fun DataOutputStream.writeNullable(value: Long?) {
        writeBoolean(value != null)
        if (value != null) writeLong(value)
    }

    private fun DataInputStream.readNullable(): Long? = if (readBoolean()) readLong() else null

    /** Text of any length (writeUTF stops at 64 KB). */
    private fun DataOutputStream.writeLongString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readLongString(): String = String(ByteArray(readInt()).also(::readFully), Charsets.UTF_8)

    private const val KIND_NOTEBOOK = 1
    private const val KIND_PAGE = 2
    private const val KIND_STROKE = 3
    private const val KIND_TEXT_BOX = 4
    private const val KIND_PURGE = 5
}
