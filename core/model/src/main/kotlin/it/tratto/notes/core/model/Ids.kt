package it.tratto.notes.core.model

import java.security.SecureRandom
import java.util.UUID

/**
 * Time-ordered UUID v7 (RFC 9562): 48-bit Unix millis + random bits. Sortable by creation time and unique
 * across devices without coordination, as required by sync (docs/SYNC.md).
 */
object Uuid7 {
    private val random = SecureRandom()

    fun generate(nowMillis: Long = System.currentTimeMillis()): UUID {
        val randA = random.nextInt() and 0x0FFF
        val msb = (nowMillis and 0xFFFF_FFFF_FFFFL shl 16) or (0x7L shl 12) or randA.toLong()
        val lsb = (random.nextLong() and 0x3FFF_FFFF_FFFF_FFFFL) or Long.MIN_VALUE // variant 0b10
        return UUID(msb, lsb)
    }
}

@JvmInline
value class NotebookId(val value: UUID) {
    companion object {
        fun new() = NotebookId(Uuid7.generate())
    }
}

@JvmInline
value class PageId(val value: UUID) {
    companion object {
        fun new() = PageId(Uuid7.generate())
    }
}

@JvmInline
value class StrokeId(val value: UUID) {
    companion object {
        fun new() = StrokeId(Uuid7.generate())
    }
}
