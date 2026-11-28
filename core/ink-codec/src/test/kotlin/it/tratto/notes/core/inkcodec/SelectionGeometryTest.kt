package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionGeometryTest {
    private val page = PageId.new()

    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float) = Stroke(
        StrokeId.new(), page, ToolType.BALLPOINT, 0, 2f,
        StrokePoints(floatArrayOf(x0, (x0 + x1) / 2, x1), floatArrayOf(y0, (y0 + y1) / 2, y1), longArrayOf(0, 5, 10)),
        0L,
    )

    private val square = floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)

    @Test
    fun contains_insideAndOutside() {
        assertTrue(SelectionGeometry.contains(square, 50f, 50f))
        assertFalse(SelectionGeometry.contains(square, 150f, 50f))
    }

    @Test
    fun selects_requiresMostSamplesInside() {
        assertTrue(SelectionGeometry.selects(square, stroke(10f, 10f, 90f, 90f)))
        assertFalse(SelectionGeometry.selects(square, stroke(90f, 50f, 300f, 50f)))
    }

    @Test
    fun groupIntoLines_ordersTopToBottomAndLeftToRight() {
        val l1b = stroke(60f, 10f, 80f, 30f)
        val l1a = stroke(10f, 12f, 40f, 28f)
        val dot = stroke(45f, 14f, 46f, 15f) // an "i" dot joins its line
        val l2 = stroke(10f, 60f, 50f, 80f)
        val lines = SelectionGeometry.groupIntoLines(listOf(l2, l1b, dot, l1a))
        assertEquals(2, lines.size)
        assertEquals(listOf(l1a, dot, l1b), lines[0])
        assertEquals(listOf(l2), lines[1])
    }

    @Test
    fun groupIntoLines_accentAboveTheWordJoinsItsLine() {
        // "più": letters 40 tall, the accent written afterwards, entirely above the letters.
        val p = stroke(10f, 100f, 40f, 140f)
        val i = stroke(45f, 110f, 55f, 140f)
        val u = stroke(60f, 110f, 90f, 140f)
        val accent = stroke(70f, 88f, 78f, 98f)
        val next = stroke(10f, 200f, 90f, 240f)
        val lines = SelectionGeometry.groupIntoLines(listOf(p, i, u, accent, next))
        assertEquals(2, lines.size)
        assertEquals(listOf(p, i, u, accent), lines[0])
    }
}
