package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EraserGeometryTest {

    /** Horizontal line y = 0 from x = 0 to x = 100, one sample every 10 units, pressure rising 0 → 1. */
    private val line = StrokePoints(
        xs = FloatArray(11) { it * 10f },
        ys = FloatArray(11),
        timesMillis = LongArray(11) { it * 10L },
        pressures = FloatArray(11) { it / 10f },
    )

    @Test
    fun touches_detectsHitWithinBrushRadius() {
        assertTrue(EraserGeometry.touches(line, strokeRadius = 2f, eraser = EraserCircle(50f, 6f, 5f)))
        assertFalse(EraserGeometry.touches(line, strokeRadius = 2f, eraser = EraserCircle(50f, 8f, 5f)))
    }

    @Test
    fun touches_betweenSamples() {
        assertTrue(EraserGeometry.touches(line, 0f, EraserCircle(55f, 1f, 2f)))
    }

    @Test
    fun cut_untouched_returnsNull() {
        assertNull(EraserGeometry.cut(line, 1f, EraserCircle(50f, 50f, 5f)))
    }

    @Test
    fun cut_middle_splitsIntoTwoPiecesCutAtBoundary() {
        val pieces = EraserGeometry.cut(line, strokeRadius = 0f, eraser = EraserCircle(50f, 0f, 5f))!!
        assertEquals(2, pieces.size)
        val left = pieces[0]
        val right = pieces[1]
        assertEquals(45f, left.xs.last(), 0.01f)
        assertEquals(55f, right.xs.first(), 0.01f)
        assertEquals(100f, right.xs.last(), 0.01f)
        // pressure interpolated at the cut, times rebased on each piece
        assertEquals(0.45f, left.pressures!!.last(), 0.001f)
        assertEquals(0.55f, right.pressures!!.first(), 0.001f)
        assertEquals(0L, right.timesMillis.first())
    }

    @Test
    fun cut_crossingSegmentWithoutSamplesInside_isStillCut() {
        // eraser radius 2 sits between samples at x = 40 and x = 50
        val pieces = EraserGeometry.cut(line, 0f, EraserCircle(45f, 0f, 2f))!!
        assertEquals(2, pieces.size)
        assertEquals(43f, pieces[0].xs.last(), 0.01f)
        assertEquals(47f, pieces[1].xs.first(), 0.01f)
    }

    @Test
    fun cut_atStart_keepsOnlyTail() {
        val pieces = EraserGeometry.cut(line, 0f, EraserCircle(0f, 0f, 15f))!!
        assertEquals(1, pieces.size)
        assertEquals(15f, pieces[0].xs.first(), 0.01f)
    }

    @Test
    fun cut_coveringEverything_returnsEmpty() {
        val pieces = EraserGeometry.cut(line, 0f, EraserCircle(50f, 0f, 80f))
        assertNotNull(pieces)
        assertTrue(pieces!!.isEmpty())
    }

    @Test
    fun cut_withoutOptionalChannels_works() {
        val plain = StrokePoints(floatArrayOf(0f, 100f), floatArrayOf(0f, 0f), longArrayOf(0, 100))
        val pieces = EraserGeometry.cut(plain, 0f, EraserCircle(50f, 0f, 10f))!!
        assertEquals(2, pieces.size)
        assertNull(pieces[0].pressures)
        assertEquals(40L, pieces[0].timesMillis.last())
    }
}
