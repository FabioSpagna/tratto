package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** RFC 9562 bit layout of UUID v7. */
class Uuid7LayoutTest {

    @Test
    fun timestampIsTruncatedTo48Bits_withoutCorruptingVersion() {
        val uuid = Uuid7.generate(Long.MAX_VALUE)
        assertEquals(7, uuid.version())
        assertEquals(2, uuid.variant())
        assertEquals(0xFFFF_FFFF_FFFFL, uuid.mostSignificantBits ushr 16)
    }

    @Test
    fun zeroTimestamp_hasVersionNibbleOnly() {
        val uuid = Uuid7.generate(0L)
        assertEquals(0L, uuid.mostSignificantBits ushr 16)
        assertEquals(7L, (uuid.mostSignificantBits ushr 12) and 0xF)
        assertTrue(uuid.toString().startsWith("00000000-0000-7"))
    }

    @Test
    fun randomBitsActuallyVary() {
        val ids = List(256) { Uuid7.generate(42L) }
        val randA = ids.map { it.mostSignificantBits and 0x0FFF }.toSet()
        val randB = ids.map { it.leastSignificantBits and 0x3FFF_FFFF_FFFF_FFFFL }.toSet()
        assertTrue(randA.size > 100)
        assertEquals(256, randB.size)
    }

    @Test
    fun textualFormIsLowercaseCanonical() {
        val text = Uuid7.generate(1_763_100_000_000L).toString()
        assertTrue(text.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")))
    }

    @Test
    fun typedIdsAreDistinct() {
        assertTrue(StrokeId.new() != StrokeId.new())
        assertTrue(PageId.new().value.version() == 7)
    }
}
