package it.tratto.notes.core.model

import kotlin.math.roundToInt

/**
 * The ruled lines of lined paper, and how typed text sits on them: every text row is exactly one ruling tall (a
 * level-1 heading two), with its baseline on a ruled line and descenders hanging below it, like ink on paper.
 */
object Ruling {
    const val SPACING = 8f * Page.UNITS_PER_MM
    /** The first ruled line, below the top margin. */
    const val TOP = 25f * Page.UNITS_PER_MM
    /** Share of the body font size below the baseline (the bundled Inter's descender). */
    const val DESCENT_EM = 0.242f

    /** Below the baseline of every row of a box at [fontSize]. */
    fun descent(fontSize: Float): Float = fontSize * DESCENT_EM

    /** Rows taken by one line of markdown: a level-1 heading takes two. */
    fun rowsOf(markdownLine: String): Int = if (markdownLine.startsWith("# ")) 2 else 1

    /**
     * Top of a text box at [fontSize] whose first line ([rows] tall) has its baseline on the ruled line nearest
     * [baseline] (never above the first one).
     */
    fun boxTopFor(baseline: Float, fontSize: Float, rows: Int = 1): Float {
        val line = TOP + ((baseline - TOP) / SPACING).roundToInt().coerceAtLeast(0) * SPACING
        return line - rows * SPACING + descent(fontSize)
    }

    /** [box] moved so that its text sits on the ruled lines (unchanged when it already does). */
    fun snapped(box: TextBox): TextBox {
        val rows = rowsOf(box.text.substringBefore('\n'))
        val baseline = box.y + rows * SPACING - descent(box.fontSize)
        val y = boxTopFor(baseline, box.fontSize, rows)
        return if (kotlin.math.abs(y - box.y) < SNAP_TOLERANCE) box else box.copy(y = y)
    }

    private const val SNAP_TOLERANCE = 0.5f
}
