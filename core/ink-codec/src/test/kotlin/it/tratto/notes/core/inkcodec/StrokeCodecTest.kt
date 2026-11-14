package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class StrokeCodecTest {

    /** A realistic handwriting-like stroke: smooth curve, ~4 ms sampling, varying pressure and tilt. */
    private fun sampleStroke(n: Int = 200, withTilt: Boolean = true, withOrientation: Boolean = true): StrokePoints {
        val random = Random(7)
        return StrokePoints(
            xs = FloatArray(n) { 100f + it * 1.7f + 20f * sin(it / 9f) },
            ys = FloatArray(n) { 300f + 35f * cos(it / 13f) + random.nextFloat() * 0.3f },
            timesMillis = LongArray(n) { it * 4L },
            pressures = FloatArray(n) { 0.2f + 0.6f * sin(it / 30f).let { s -> s * s } },
            tilts = if (withTilt) FloatArray(n) { (0.3 + 0.2 * sin(it / 50.0)).toFloat() } else null,
            orientations = if (withOrientation) FloatArray(n) { (PI + 0.5 * cos(it / 40.0)).toFloat() } else null,
        )
    }

    @Test
    fun roundTrip_keepsAllChannelsWithinQuantization() {
        val original = sampleStroke()
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))

        assertArrayEquals(original.xs, decoded.xs, 0.051f)
        assertArrayEquals(original.ys, decoded.ys, 0.051f)
        assertArrayEquals(original.timesMillis, decoded.timesMillis)
        assertArrayEquals(original.pressures, decoded.pressures, 0.001f)
        assertArrayEquals(original.tilts, decoded.tilts, 0.001f)
        assertArrayEquals(original.orientations, decoded.orientations, 0.001f)
    }

    @Test
    fun roundTrip_withoutOptionalChannels_staysNull() {
        val original = StrokePoints(floatArrayOf(1f, 2f), floatArrayOf(3f, 4f), longArrayOf(0, 5))
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))
        assertNull(decoded.pressures)
        assertNull(decoded.tilts)
        assertNull(decoded.orientations)
        assertArrayEquals(floatArrayOf(1f, 2f), decoded.xs, 0f)
    }

    @Test
    fun roundTrip_negativeCoordinates_andSinglePoint() {
        val original = StrokePoints(floatArrayOf(-12.34f), floatArrayOf(-0.05f), longArrayOf(0), floatArrayOf(1f))
        val decoded = StrokeCodec.decode(StrokeCodec.encode(original))
        assertArrayEquals(original.xs, decoded.xs, 0.051f)
        assertArrayEquals(original.ys, decoded.ys, 0.051f)
    }

    @Test
    fun encode_isCompact() {
        val stroke = sampleStroke(n = 500)
        val bytesPerPoint = StrokeCodec.encode(stroke).size / 500.0
        assertTrue("expected < 9 bytes/point with all channels, was $bytesPerPoint", bytesPerPoint < 9)
        val penOnly = sampleStroke(n = 500, withTilt = false, withOrientation = false)
        val penBytes = StrokeCodec.encode(penOnly).size / 500.0
        assertTrue("expected < 6 bytes/point with pressure only, was $penBytes", penBytes < 6)
    }

    @Test
    fun encode_startsWithVersion() {
        assertEquals(StrokeCodec.VERSION, StrokeCodec.encode(sampleStroke(n = 3))[0].toInt())
    }

    @Test(expected = StrokeFormatException::class)
    fun decode_unknownVersion_throws() {
        StrokeCodec.decode(byteArrayOf(99, 0, 0))
    }

    @Test(expected = StrokeFormatException::class)
    fun decode_truncatedData_throws() {
        val bytes = StrokeCodec.encode(sampleStroke(n = 10))
        StrokeCodec.decode(bytes.copyOf(bytes.size - 3))
    }

    @Test(expected = StrokeFormatException::class)
    fun decode_trailingBytes_throws() {
        StrokeCodec.decode(StrokeCodec.encode(sampleStroke(n = 2)) + byteArrayOf(1))
    }
}
