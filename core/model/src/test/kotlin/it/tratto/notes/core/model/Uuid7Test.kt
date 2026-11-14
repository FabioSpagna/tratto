package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Uuid7Test {

    @Test
    fun generate_setsVersion7AndRfcVariant() {
        val uuid = Uuid7.generate()
        assertEquals(7, uuid.version())
        assertEquals(2, uuid.variant())
    }

    @Test
    fun generate_embedsTimestampInMostSignificantBits() {
        val millis = 1_763_100_000_000L
        val uuid = Uuid7.generate(millis)
        assertEquals(millis, uuid.mostSignificantBits ushr 16)
    }

    @Test
    fun generate_laterTimestamp_sortsAfter() {
        val earlier = Uuid7.generate(1_000L).toString()
        val later = Uuid7.generate(2_000L).toString()
        assertTrue(earlier < later)
    }

    @Test
    fun generate_manyIds_areUnique() {
        val ids = List(10_000) { Uuid7.generate(42L) }.toSet()
        assertEquals(10_000, ids.size)
    }
}
