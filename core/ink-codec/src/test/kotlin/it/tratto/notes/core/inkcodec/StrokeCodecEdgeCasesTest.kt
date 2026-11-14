package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class StrokeCodecEdgeCasesTest {

    @Test
    fun roundTrip_emptyStroke() {
        val empty = StrokePoints(FloatArray(0), FloatArray(0), LongArray(0), FloatArray(0))
        val decoded = StrokeCodec.decode(StrokeCodec.encode(empty))
        assertEquals(0, decoded.size)
        assertEquals(0, decoded.pressures!!.size)
    }

    @Test
    fun roundTrip_deltaOverflowingInt_wrapsAndDecodesCorrectly() {
        // ±2e8 units → ±2e9 quantized: the delta (4e9) overflows Int; two's complement wrap must round-trip.
        val original = StrokePoints(
            xs = floatArrayOf(-2e8f, 2e8f, -2e8f),
            ys = floatArrayOf(2e8f, -2e8f, 0f),
            timesMillis = longArrayOf(0, 1, 2),
        )
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))
        assertArrayEquals(original.xs, decoded.xs, 1f)
        assertArrayEquals(original.ys, decoded.ys, 1f)
    }

    @Test
    fun roundTrip_longStrokeWithLargeTimeGaps() {
        val n = 100_000
        val original = StrokePoints(
            xs = FloatArray(n) { (it % 1000).toFloat() },
            ys = FloatArray(n) { (it / 1000).toFloat() },
            timesMillis = LongArray(n) { it * 50_000_000L }, // up to 5e12 ms: beyond Int range
            pressures = FloatArray(n) { (it % 100) / 100f },
        )
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))
        assertArrayEquals(original.timesMillis, decoded.timesMillis)
        assertArrayEquals(original.xs, decoded.xs, 0.051f)
        assertArrayEquals(original.pressures, decoded.pressures, 0.001f)
    }

    @Test
    fun roundTrip_channelExtremes() {
        val original = StrokePoints(
            xs = floatArrayOf(0f, 1000f, 0f),
            ys = floatArrayOf(1414f, 0f, 1414f),
            timesMillis = longArrayOf(0, 0, 0), // equal times are allowed
            pressures = floatArrayOf(0f, 1f, 0f),
            tilts = floatArrayOf(0f, (Math.PI / 2).toFloat(), 0f),
            orientations = floatArrayOf(0f, (2 * Math.PI).toFloat() - 0.001f, 0f),
        )
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))
        assertArrayEquals(original.pressures, decoded.pressures, 0.001f)
        assertArrayEquals(original.tilts, decoded.tilts, 0.002f)
        assertArrayEquals(original.orientations, decoded.orientations, 0.002f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encode_decreasingTimes_throws() {
        StrokeCodec.encode(StrokePoints(floatArrayOf(0f, 1f), floatArrayOf(0f, 1f), longArrayOf(10, 5)))
    }

    @Test
    fun reEncodingDecodedData_isStable() {
        val original = StrokePoints(
            xs = floatArrayOf(0.04f, 12.36f, 999.95f),
            ys = floatArrayOf(-0.05f, 0.05f, 1413.99f),
            timesMillis = longArrayOf(0, 7, 9),
            pressures = floatArrayOf(0.3333f, 0.6667f, 0.9999f),
        )
        val once = StrokeCodec.encode(original)
        val twice = StrokeCodec.encode(StrokeCodec.decode(once))
        assertArrayEquals(once, twice)
    }

    @Test
    fun decode_randomGarbage_onlyThrowsStrokeFormatException() {
        val random = Random(1234)
        repeat(20_000) {
            val bytes = ByteArray(random.nextInt(1, 64)).also(random::nextBytes)
            bytes[0] = StrokeCodec.VERSION.toByte()
            try {
                StrokeCodec.decode(bytes)
            } catch (_: StrokeFormatException) {
                // expected for malformed data
            } catch (e: Throwable) {
                fail("unexpected ${e::class.simpleName} for ${bytes.joinToString()}: ${e.message}")
            }
        }
    }

    @Test
    fun zigZagAndVarint_extremeValues() {
        val values = intArrayOf(0, 1, -1, 63, -64, 64, Int.MAX_VALUE, Int.MIN_VALUE, Int.MAX_VALUE - 1, Int.MIN_VALUE + 1)
        val writer = ByteWriter(capacity = 1)
        values.forEach(writer::writeZigZag)
        writer.writeVarint(Long.MAX_VALUE)
        writer.writeVarint(0L)
        val reader = ByteReader(writer.toByteArray())
        values.forEach { assertEquals(it, reader.readZigZag()) }
        assertEquals(Long.MAX_VALUE, reader.readVarint())
        assertEquals(0L, reader.readVarint())
        assertEquals(false, reader.hasRemaining())
    }

    @Test(expected = StrokeFormatException::class)
    fun readVarint_tooLong_throws() {
        ByteReader(ByteArray(12) { 0xFF.toByte() }).readVarint()
    }
}
