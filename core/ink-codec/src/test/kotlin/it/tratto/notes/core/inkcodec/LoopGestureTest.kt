package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LoopGestureTest {
    /** An ellipse around (cx, cy), drawn over [turn] of a full turn. */
    private fun arc(cx: Float, cy: Float, rx: Float, ry: Float, turn: Float) = StrokePoints(
        xs = FloatArray(40) { cx + rx * cos(2 * PI * turn * it / 39).toFloat() },
        ys = FloatArray(40) { cy + ry * sin(2 * PI * turn * it / 39).toFloat() },
        timesMillis = LongArray(40) { it * 8L },
    )

    @Test
    fun aCircleAroundAWord_isALoopContainingIt() {
        val polygon = assertNotNull(SelectionGeometry.loop(arc(160f, 220f, 80f, 30f, 1f)))
        assertTrue(SelectionGeometry.contains(polygon!!, 160f, 220f))
    }

    @Test
    fun anAlmostClosedCircle_stillCounts() {
        assertNotNull(SelectionGeometry.loop(arc(160f, 220f, 80f, 30f, 0.92f)))
    }

    @Test
    fun aCOrAUOrATinyLetter_isNotALoop() {
        assertNull(SelectionGeometry.loop(arc(160f, 220f, 80f, 30f, 0.5f)))
        assertNull(SelectionGeometry.loop(arc(160f, 220f, 4f, 4f, 1f)))
    }

    private fun <T> assertNotNull(value: T?): T? = value.also { org.junit.Assert.assertNotNull(it) }
}
