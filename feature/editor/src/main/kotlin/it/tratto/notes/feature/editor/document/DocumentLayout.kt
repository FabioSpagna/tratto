package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.Page

/**
 * Pages stacked vertically in document ("world") coordinates, separated by [GAP]. Page coordinates are world
 * coordinates translated by the page top, so strokes stay valid if pages are reordered.
 */
class DocumentLayout(private val pages: List<Page>) {
    private val tops: FloatArray = FloatArray(pages.size).also { tops ->
        var y = 0f
        pages.forEachIndexed { i, page ->
            tops[i] = y
            y += page.height + GAP
        }
    }

    val width: Float = pages.maxOfOrNull { it.width } ?: 0f
    val height: Float = if (pages.isEmpty()) 0f else tops.last() + pages.last().height

    fun pageTop(index: Int): Float = tops[index]

    /** Index of the page containing world y, the nearest page when y falls in a gap, or -1 if there are no pages. */
    fun pageIndexAt(worldY: Float): Int {
        if (pages.isEmpty()) return -1
        for (i in pages.indices) {
            if (worldY < tops[i] + pages[i].height + GAP / 2) return i
        }
        return pages.lastIndex
    }

    /** Indices of pages intersecting the world range [top, bottom]. */
    fun visiblePages(top: Float, bottom: Float): IntRange {
        val first = pages.indices.firstOrNull { tops[it] + pages[it].height >= top } ?: return IntRange.EMPTY
        val last = pages.indices.lastOrNull { tops[it] <= bottom } ?: return IntRange.EMPTY
        return first..last
    }

    companion object {
        const val GAP = 48f
    }
}
