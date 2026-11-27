package it.tratto.notes.feature.editor.text

import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Words

/**
 * Correcting typed text with the pen (docs: design "Testo B"): handwriting written over words replaces them, and
 * handwriting after a caret "∧" drawn between two words is inserted there. Positions are page units; text offsets
 * are in the box's markdown source.
 */
object PenCorrection {

    /** Where a caret inserts: [index] in the source, [beforeWord] when it is in front of the line's first word. */
    data class Insertion(val index: Int, val beforeWord: Boolean, val area: Bounds)

    /** Words of one box the handwriting [area] lies on: they share at least a quarter of the smaller of the two areas. */
    fun wordsUnder(area: Bounds, placed: List<PlacedWord>): List<PlacedWord> = placed.filter { overlap(area, it.bounds) >= MIN_OVERLAP }

    /**
     * The insertion point of a caret with apex at [x] and bottom at [bottom]: in a gap between two words of a line
     * (or just before its first word or after its last), with the caret's foot on that line or just under it.
     */
    fun caretAt(text: String, placed: List<PlacedWord>, x: Float, bottom: Float): Insertion? {
        for (line in placed.groupBy { it.bounds.minY }.values) {
            val words = line.sortedBy { it.bounds.minX }
            val h = words.first().bounds.let { it.maxY - it.minY }
            val top = words.first().bounds.minY
            if (bottom < top + h * FOOT_FROM_TOP || bottom > top + h * FOOT_BELOW) continue
            val area = Bounds(x - h * AREA_BEFORE, top - h * AREA_ABOVE, x + h * AREA_AFTER, bottom + h)
            if (x < words.first().bounds.minX && x >= words.first().bounds.minX - h * EDGE_REACH) {
                return sourceRange(text, words.first())?.let { Insertion(it.first, beforeWord = true, area = area) }
            }
            words.forEachIndexed { i, left ->
                val right = words.getOrNull(i + 1)
                val limit = right?.bounds?.minX ?: (left.bounds.maxX + h * EDGE_REACH)
                if (x >= left.bounds.maxX - h * GAP_SLACK && x <= limit + h * GAP_SLACK) {
                    return sourceRange(text, left)?.let { Insertion(it.last + 1, beforeWord = false, area = area) }
                }
            }
        }
        return null
    }

    /** [text] with [written] put in at [insertion], separated by spaces. */
    fun insert(text: String, insertion: Insertion, written: String): String =
        if (insertion.beforeWord) text.replaceRange(insertion.index, insertion.index, "$written ")
        else text.replaceRange(insertion.index, insertion.index, " $written")

    /** [text] with the words from the first to the last of [words] replaced by [written]; null when there are none. */
    fun replace(text: String, words: List<PlacedWord>, written: String): String? {
        val ranges = words.mapNotNull { sourceRange(text, it) }
        if (ranges.isEmpty()) return null
        return text.replaceRange(ranges.minOf { it.first }, ranges.maxOf { it.last } + 1, written)
    }

    private fun sourceRange(text: String, word: PlacedWord): IntRange? = Words.rangesOf(text, word.word).getOrNull(word.occurrence)

    /** Shared area relative to the smaller of the two. */
    private fun overlap(a: Bounds, b: Bounds): Float {
        val w = minOf(a.maxX, b.maxX) - maxOf(a.minX, b.minX)
        val h = minOf(a.maxY, b.maxY) - maxOf(a.minY, b.minY)
        if (w <= 0f || h <= 0f) return 0f
        val smaller = minOf((a.maxX - a.minX) * (a.maxY - a.minY), (b.maxX - b.minX) * (b.maxY - b.minY)).coerceAtLeast(1f)
        return w * h / smaller
    }

    private const val MIN_OVERLAP = 0.25f
    /** The caret's foot, in line heights from the line's top: from inside the line to a little under it. */
    private const val FOOT_FROM_TOP = 0.3f
    private const val FOOT_BELOW = 2.2f
    private const val GAP_SLACK = 0.2f
    private const val EDGE_REACH = 2f
    /** Where the handwriting to insert is expected around the caret, in line heights. */
    private const val AREA_BEFORE = 3f
    private const val AREA_ABOVE = 3f
    private const val AREA_AFTER = 12f
}
