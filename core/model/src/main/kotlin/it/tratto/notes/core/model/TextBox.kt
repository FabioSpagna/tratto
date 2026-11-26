package it.tratto.notes.core.model

import java.util.UUID

@JvmInline
value class TextBoxId(val value: UUID) {
    companion object {
        fun new() = TextBoxId(Uuid7.generate())
    }
}

/**
 * Editable typed text placed on a page (e.g. converted handwriting). Position and width in page units.
 * [doubts]: words the recognizer was unsure of (as written in [text]) → other readings, most likely first.
 * [sourceStrokeIds]: the handwriting it was converted from (kept as tombstones, so it can be brought back).
 */
data class TextBox(
    val id: TextBoxId,
    val pageId: PageId,
    val x: Float,
    val y: Float,
    val width: Float,
    val text: String,
    val fontSize: Float = DEFAULT_FONT_SIZE,
    val doubts: Map<String, List<String>> = emptyMap(),
    val sourceStrokeIds: List<StrokeId> = emptyList(),
) {
    /** Doubts that still apply to [newText] (a word no longer in the text is no longer doubtful). */
    fun doubtsStillIn(newText: String): Map<String, List<String>> {
        val words = Words.of(newText).toSet()
        return doubts.filterKeys { it in words }
    }

    companion object {
        /** ≈ 5 mm cap height on A4. */
        const val DEFAULT_FONT_SIZE = 24f
    }
}

/** Recognized text of one handwritten line, with its area on the page (used by search to highlight results). */
data class RecognizedSegment(
    val pageId: PageId,
    val bounds: Bounds,
    val text: String,
)
