package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Numerical edge cases of [EraserGeometry]: samples on the boundary, zero-length segments, tangents, dots. */
class EraserGeometryEdgeCasesTest {

    private fun points(vararg xy: Float): StrokePoints {
        val n = xy.size / 2
        return StrokePoints(
            xs = FloatArray(n) { xy[2 * it] },
            ys = FloatArray(n) { xy[2 * it + 1] },
            timesMillis = LongArray(n) { it * 10L },
        )
    }

    /** Every remaining sample must lie outside (or on) the erased circle. */
    private fun assertNothingInside(pieces: List<StrokePoints>, c: EraserCircle) {
        for (piece in pieces) {
            for (i in 0 until piece.size) {
                val dx = piece.xs[i] - c.x
                val dy = piece.ys[i] - c.y
                assertTrue(
                    "sample (${piece.xs[i]}, ${piece.ys[i]}) is inside the eraser",
                    dx * dx + dy * dy >= c.radius * c.radius - 1e-3f,
                )
            }
        }
    }

    @Test
    fun cut_firstSampleExactlyOnBoundaryMovingOutward_keepsTheStroke() {
        // Starts on the circle and leaves it: nothing of the centre line is strictly inside, so the stroke is
        // reported as untouched (null) and survives unchanged.
        val stroke = points(5f, 0f, 10f, 0f, 20f, 0f)
        assertNull("the stroke must survive untouched", EraserGeometry.cut(stroke, 0f, EraserCircle(0f, 0f, 5f)))
    }

    @Test
    fun cut_sampleExactlyOnBoundaryThenInside_doesNotInvertInsideOutside() {
        // A outside, B exactly on the boundary, C at the centre (inside), D outside.
        val eraser = EraserCircle(0f, 0f, 10f)
        val stroke = points(-20f, 0f, -10f, 0f, 0f, 0f, 20f, 0f)
        val pieces = EraserGeometry.cut(stroke, 0f, eraser)!!
        assertNothingInside(pieces, eraser)
        assertEquals("expected the left and the right remainder", 2, pieces.size)
        assertEquals(20f, pieces.last().xs.last(), 1e-3f)
    }

    @Test
    fun cut_duplicateSamples_zeroLengthSegments_areHandled() {
        val eraser = EraserCircle(0f, 0f, 5f)
        val stroke = points(-20f, 0f, -20f, 0f, 0f, 0f, 0f, 0f, 20f, 0f, 20f, 0f)
        val pieces = EraserGeometry.cut(stroke, 0f, eraser)!!
        assertEquals(2, pieces.size)
        assertNothingInside(pieces, eraser)
        assertEquals(-5f, pieces[0].xs.last(), 1e-3f)
        assertEquals(5f, pieces[1].xs.first(), 1e-3f)
    }

    @Test
    fun cut_zeroLengthStrokeInside_isRemovedEntirely() {
        val pieces = EraserGeometry.cut(points(1f, 1f, 1f, 1f, 1f, 1f), 0f, EraserCircle(0f, 0f, 5f))
        assertNotNull(pieces)
        assertTrue(pieces!!.isEmpty())
    }

    @Test
    fun cut_singleSampleDot() {
        val dot = points(10f, 10f)
        assertTrue(EraserGeometry.cut(dot, 2f, EraserCircle(13f, 10f, 2f))!!.isEmpty())
        assertNull(EraserGeometry.cut(dot, 2f, EraserCircle(20f, 10f, 2f)))
    }

    @Test
    fun cut_tangentEraser_changesNothing() {
        // The circle only grazes the centre line: touches() says yes, but nothing can be removed. Returning a copy
        // of the whole stroke makes EraseSession replace it with an identical stroke (new id, no-op undo entry).
        val stroke = points(-10f, 5f, 10f, 5f)
        val pieces = EraserGeometry.cut(stroke, 0f, EraserCircle(0f, 0f, 5f))
        assertTrue("a grazing eraser must not rewrite the stroke", pieces == null || pieces.single() == stroke)
        assertNull("a grazing eraser must report 'untouched'", pieces)
    }

    @Test
    fun cut_eraserCrossesThroughWithEndpointsOutside_twoPieces() {
        val eraser = EraserCircle(0f, 0f, 3f)
        val pieces = EraserGeometry.cut(points(-50f, 0f, 50f, 0f), 0f, eraser)!!
        assertEquals(2, pieces.size)
        assertEquals(-3f, pieces[0].xs.last(), 1e-3f)
        assertEquals(3f, pieces[1].xs.first(), 1e-3f)
        assertNothingInside(pieces, eraser)
    }

    @Test
    fun cut_zigzagThroughEraser_neverKeepsSamplesInside() {
        // A dense scribble crossing the eraser many times, with samples landing near the boundary.
        val n = 400
        val stroke = StrokePoints(
            xs = FloatArray(n) { -50f + it * 0.25f },
            ys = FloatArray(n) { if (it % 2 == 0) -7f else 7f },
            timesMillis = LongArray(n) { it.toLong() },
        )
        val eraser = EraserCircle(0f, 0f, 7f)
        val pieces = EraserGeometry.cut(stroke, 0f, eraser)!!
        assertNothingInside(pieces, eraser)
        assertTrue(pieces.all { it.size >= 2 })
    }

    @Test
    fun cut_timesAreRebasedAndNonDecreasing() {
        val pieces = EraserGeometry.cut(points(0f, 0f, 10f, 0f, 20f, 0f, 30f, 0f, 40f, 0f), 0f, EraserCircle(20f, 0f, 4f))!!
        for (piece in pieces) {
            assertEquals(0L, piece.timesMillis.first())
            for (i in 1 until piece.size) assertTrue(piece.timesMillis[i] >= piece.timesMillis[i - 1])
        }
    }
}
