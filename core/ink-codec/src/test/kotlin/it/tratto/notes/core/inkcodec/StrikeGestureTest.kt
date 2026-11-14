package it.tratto.notes.core.inkcodec

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrikeGestureTest {
    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, wobble: Float = 0f) = StrokePoints(
        xs = FloatArray(20) { x0 + (x1 - x0) * it / 19 },
        ys = FloatArray(20) { y0 + (y1 - y0) * it / 19 + if (it % 2 == 0) wobble else -wobble },
        timesMillis = LongArray(20) { it * 8L },
    )

    private val word = Bounds(100f, 200f, 220f, 240f) // a word 40 units tall

    @Test
    fun straightHorizontalLine_isAStrike() {
        assertNotNull(SelectionGeometry.strikeLine(line(90f, 220f, 230f, 222f)))
    }

    @Test
    fun curvedOrSteepOrShortLines_areNotStrikes() {
        assertNull(SelectionGeometry.strikeLine(line(90f, 220f, 230f, 222f, wobble = 15f)))
        assertNull(SelectionGeometry.strikeLine(line(90f, 200f, 120f, 300f)))
        assertNull(SelectionGeometry.strikeLine(line(90f, 220f, 110f, 220f)))
    }

    @Test
    fun throughTheMiddle_strikes_butUnderline_doesNot() {
        val through = SelectionGeometry.strikeLine(line(90f, 220f, 230f, 220f))!!
        val under = SelectionGeometry.strikeLine(line(90f, 242f, 230f, 242f))!!
        assertTrue(SelectionGeometry.strikes(through, word))
        assertFalse(SelectionGeometry.strikes(under, word))
    }

    @Test
    fun lineCoveringOnlyPartOfTheWord_doesNotStrike() {
        val partial = SelectionGeometry.strikeLine(line(180f, 220f, 260f, 220f))!!
        assertFalse(SelectionGeometry.strikes(partial, word))
    }
}
