package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkGesturesTest {
    private fun points(vararg xy: Float): StrokePoints {
        // Densify each segment so straightness is measured on realistic samples.
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        for (i in 0 until xy.size / 2 - 1) {
            for (k in 0 until 5) {
                val t = k / 5f
                xs += xy[2 * i] + (xy[2 * i + 2] - xy[2 * i]) * t
                ys += xy[2 * i + 1] + (xy[2 * i + 3] - xy[2 * i + 1]) * t
            }
        }
        xs += xy[xy.size - 2]
        ys += xy[xy.size - 1]
        return StrokePoints(xs.toFloatArray(), ys.toFloatArray(), LongArray(xs.size) { it * 8L })
    }

    @Test
    fun zigzagOverAWord_isAScribble() {
        val w = points(100f, 240f, 110f, 200f, 120f, 240f, 130f, 200f, 140f, 240f, 150f, 200f, 160f, 240f)
        assertNotNull(InkGestures.scribble(w))
    }

    @Test
    fun backAndForthSideways_isAScribble() {
        val s = points(100f, 220f, 200f, 222f, 102f, 226f, 198f, 228f, 104f, 232f)
        assertNotNull(InkGestures.scribble(s))
    }

    @Test
    fun straightLinesAndLoopsAreNotScribbles() {
        assertNull(InkGestures.scribble(points(90f, 220f, 230f, 222f)))
        assertNull(InkGestures.scribble(points(100f, 200f, 140f, 200f, 140f, 240f, 100f, 240f, 100f, 200f)))
        // Two humps ("n"-like): not enough reversals.
        assertNull(InkGestures.scribble(points(100f, 240f, 105f, 200f, 115f, 240f, 120f, 200f, 130f, 240f)))
    }

    @Test
    fun caretBetweenWords_isRecognized() {
        val (x, y) = InkGestures.caret(points(100f, 260f, 110f, 240f, 120f, 260f))!!
        assertEquals(110f, x, 0.01f)
        assertEquals(260f, y, 0.01f)
    }

    @Test
    fun vAndFlatStrokes_areNotCarets() {
        assertNull(InkGestures.caret(points(100f, 240f, 110f, 260f, 120f, 240f))) // "v"
        assertNull(InkGestures.caret(points(100f, 260f, 160f, 258f, 220f, 260f))) // nearly flat
        assertNull(InkGestures.caret(points(120f, 260f, 110f, 240f, 100f, 260f))) // right to left
    }

    @Test
    fun coversNeedsMostOfTheWord() {
        val word = Bounds(100f, 200f, 200f, 240f)
        assertTrue(InkGestures.covers(Bounds(95f, 205f, 190f, 238f), word))
        assertFalse(InkGestures.covers(Bounds(170f, 205f, 260f, 238f), word))
        assertFalse(InkGestures.covers(Bounds(95f, 236f, 205f, 250f), word))
    }

    @Test
    fun lineSplitsIntoWordsAtWideGaps() {
        val page = PageId.new()
        fun letter(x: Float) = Stroke(StrokeId.new(), page, ToolType.BALLPOINT, 0, 2f, points(x, 240f, x + 10f, 200f, x + 20f, 240f), 0L)
        val line = listOf(letter(100f), letter(122f), letter(144f), letter(200f), letter(222f))
        val words = SelectionGeometry.groupIntoWords(line)
        assertEquals(listOf(3, 2), words.map { it.size })
        assertEquals(2, SelectionGeometry.wordsInReadingOrder(line).size)
    }
}
