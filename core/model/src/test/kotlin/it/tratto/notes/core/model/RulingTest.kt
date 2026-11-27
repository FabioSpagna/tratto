package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RulingTest {
    private val fontSize = TextBox.DEFAULT_FONT_SIZE

    /** Baseline of the first row of a box at [y]. */
    private fun baseline(y: Float, rows: Int = 1) = y + rows * Ruling.SPACING - Ruling.descent(fontSize)

    @Test
    fun boxTop_putsTheBaselineOnTheNearestRuledLine() {
        val thirdLine = Ruling.TOP + 2 * Ruling.SPACING
        assertEquals(thirdLine, baseline(Ruling.boxTopFor(thirdLine + 10f, fontSize)), 0.01f)
        assertEquals(thirdLine, baseline(Ruling.boxTopFor(thirdLine - 12f, fontSize)), 0.01f)
        assertEquals(Ruling.TOP, baseline(Ruling.boxTopFor(5f, fontSize)), 0.01f) // never above the first line
    }

    @Test
    fun headingFirstLine_takesTwoRows() {
        val line = Ruling.TOP + 4 * Ruling.SPACING
        assertEquals(line, baseline(Ruling.boxTopFor(line, fontSize, rows = 2), rows = 2), 0.01f)
        assertEquals(2, Ruling.rowsOf("# Titolo"))
        assertEquals(1, Ruling.rowsOf("## Sezione"))
    }

    @Test
    fun snapped_movesLooseBoxes_keepsAlignedOnes() {
        val loose = TextBox(TextBoxId.new(), PageId.new(), x = 10f, y = 200f, width = 300f, text = "ciao")
        val snapped = Ruling.snapped(loose)
        assertEquals(0f, (baseline(snapped.y) - Ruling.TOP) % Ruling.SPACING, 0.01f)
        assertSame(snapped, Ruling.snapped(snapped))
    }
}
