package it.tratto.notes.core.inkcodec

/** Minimal growable byte buffer with LEB128 varints and zigzag encoding. */
internal class ByteWriter(capacity: Int) {
    private var buffer = ByteArray(capacity.coerceAtLeast(16))
    private var length = 0

    fun writeByte(value: Int) {
        ensure(1)
        buffer[length++] = value.toByte()
    }

    fun writeVarint(value: Long) {
        require(value >= 0) { "varint must be non-negative" }
        var v = value
        while (v >= 0x80) {
            writeByte(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        writeByte(v.toInt())
    }

    fun writeZigZag(value: Int) = writeVarint(((value shl 1) xor (value shr 31)).toLong() and 0xFFFF_FFFFL)

    fun toByteArray(): ByteArray = buffer.copyOf(length)

    private fun ensure(extra: Int) {
        if (length + extra > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, length + extra))
    }
}

internal class ByteReader(private val bytes: ByteArray) {
    private var position = 0

    fun hasRemaining(): Boolean = position < bytes.size

    fun readByte(): Int {
        if (position >= bytes.size) throw StrokeFormatException("unexpected end of stroke data")
        return bytes[position++].toInt() and 0xFF
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (shift > 63) throw StrokeFormatException("varint too long")
            val b = readByte()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    fun readZigZag(): Int {
        val raw = readVarint().toInt()
        return (raw ushr 1) xor -(raw and 1)
    }
}
