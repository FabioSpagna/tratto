package it.tratto.notes.feature.editor.text

import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Stroke

/** How a converted handwritten line is typeset: body text or a heading, optionally bold. */
data class LineStyle(val heading: Int = 0, val bold: Boolean = false)

/**
 * The user's usual handwriting (line height and pen pressure, medians of recent lines), so a line is judged in
 * context: only writing clearly bigger than usual becomes a heading, only clearly harder pressure becomes bold.
 * Typed text keeps one body size instead of following every small change of the handwriting.
 */
class HandwritingProfile {
    private val heights = ArrayDeque<Float>()
    private val pressures = ArrayDeque<Float>()

    /** Learns from existing handwriting (e.g. the notebook just opened); drawings are left out. */
    fun observe(strokes: List<Stroke>) {
        val writing = DrawingFilter.split(strokes, emptyList(), usualHeight()).text
        SelectionGeometry.groupIntoLines(writing).forEach(::classify)
    }

    /** Style of one handwritten line; body lines also update the profile (headings would skew the medians). */
    fun classify(line: List<Stroke>): LineStyle {
        val style = styleOf(line)
        if (style.heading == 0) remember(line, withPressure = !style.bold)
        return style
    }

    private fun styleOf(line: List<Stroke>): LineStyle {
        val height = heightOf(line)
        val ratio = height / usualHeight()
        val heading = when {
            ratio >= HEADING1_RATIO -> 1
            ratio >= HEADING2_RATIO -> 2
            else -> 0
        }
        return LineStyle(heading, bold = heading == 0 && isPressed(line))
    }

    private fun isPressed(line: List<Stroke>): Boolean {
        if (pressures.size < MIN_SAMPLES) return false
        val pressure = pressureOf(line) ?: return false
        val usual = median(pressures)
        return pressure >= usual * BOLD_RATIO && pressure >= usual + BOLD_MIN_DELTA
    }

    private fun remember(line: List<Stroke>, withPressure: Boolean) {
        // Dots, dashes and lone accents are not lines of writing: they would make normal writing look huge.
        if (heightOf(line) < MIN_LINE_HEIGHT) return
        heights.addLast(heightOf(line))
        if (withPressure) pressureOf(line)?.let { pressures.addLast(it) }
        while (heights.size > MAX_SAMPLES) heights.removeFirst()
        while (pressures.size > MAX_SAMPLES) pressures.removeFirst()
    }

    /** Until a few lines are known, a typical A4 handwriting line (≈ 8.5 mm) is the reference. */
    fun usualHeight(): Float = if (heights.size < MIN_SAMPLES) DEFAULT_LINE_HEIGHT else median(heights).coerceAtLeast(MIN_LINE_HEIGHT)

    /** Lines shorter than this (page units, ≈ 3 mm) are marks, not writing: never converted on their own. */
    fun isWriting(line: List<Stroke>): Boolean = heightOf(line) >= MIN_LINE_HEIGHT

    private fun heightOf(line: List<Stroke>): Float = SelectionGeometry.boundsOf(line).let { it.maxY - it.minY }

    private fun pressureOf(line: List<Stroke>): Float? {
        var sum = 0.0
        var count = 0
        line.forEach { stroke -> stroke.points.pressures?.forEach { sum += it; count++ } }
        return if (count == 0) null else (sum / count).toFloat()
    }

    private fun median(values: Collection<Float>): Float = values.sorted()[values.size / 2]

    companion object {
        const val DEFAULT_LINE_HEIGHT = 40f
        const val MIN_LINE_HEIGHT = 15f
        const val HEADING1_RATIO = 2.3f
        const val HEADING2_RATIO = 1.7f
        const val BOLD_RATIO = 1.25f
        const val BOLD_MIN_DELTA = 0.12f
        const val MIN_SAMPLES = 3
        const val MAX_SAMPLES = 60
    }
}
