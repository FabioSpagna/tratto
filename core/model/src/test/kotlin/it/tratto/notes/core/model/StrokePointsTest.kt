package it.tratto.notes.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokePointsTest {

    private val points = StrokePoints(
        xs = floatArrayOf(10f, 20f, 5f, 30f),
        ys = floatArrayOf(1f, -4f, 8f, 2f),
        timesMillis = longArrayOf(0, 8, 16, 24),
        pressures = floatArrayOf(0.1f, 0.5f, 0.9f, 0.3f),
    )

    @Test
    fun bounds_coversAllSamples() {
        assertEquals(Bounds(5f, -4f, 30f, 8f), points.bounds())
    }

    @Test
    fun slice_keepsRangeAndRebasesTime() {
        val slice = points.slice(1, 3)
        assertArrayEquals(floatArrayOf(20f, 5f), slice.xs, 0f)
        assertArrayEquals(longArrayOf(0, 8), slice.timesMillis)
        assertArrayEquals(floatArrayOf(0.5f, 0.9f), slice.pressures, 0f)
        assertNull(slice.tilts)
    }

    @Test(expected = IllegalArgumentException::class)
    fun constructor_rejectsMismatchedSizes() {
        StrokePoints(floatArrayOf(1f), floatArrayOf(1f, 2f), longArrayOf(0))
    }

    @Test
    fun bounds_intersectsAndInflate() {
        val a = Bounds(0f, 0f, 10f, 10f)
        assertTrue(a.intersects(Bounds(10f, 10f, 20f, 20f)))
        assertFalse(a.intersects(Bounds(11f, 11f, 20f, 20f)))
        assertTrue(a.inflate(1f).intersects(Bounds(11f, 11f, 20f, 20f)))
    }

    @Test
    fun equals_comparesContent() {
        val copy = StrokePoints(points.xs.copyOf(), points.ys.copyOf(), points.timesMillis.copyOf(), points.pressures?.copyOf())
        assertEquals(points, copy)
    }
}
