package it.tratto.notes.feature.editor.text

/** Text with a selection [start, end), as in a text field. */
data class TextEdit(val text: String, val start: Int, val end: Int)

/** Formatting commands of the in-place editor, applied to the markdown source. */
object MarkdownEditing {

    /** Wraps the selection (or the word under the cursor) in [marker]; unwraps it when already wrapped. */
    fun toggleInline(edit: TextEdit, marker: String): TextEdit {
        val (start, end) = if (edit.start == edit.end) wordAt(edit.text, edit.start) else edit.start to edit.end
        val text = edit.text
        val wrapped = start >= marker.length && text.startsWith(marker, start - marker.length) && text.startsWith(marker, end)
        if (wrapped && !(marker == "*" && isBoldMarker(text, start, end))) {
            val unwrapped = text.removeRange(end, end + marker.length).removeRange(start - marker.length, start)
            return TextEdit(unwrapped, start - marker.length, end - marker.length)
        }
        if (start == end) {
            val inserted = text.substring(0, start) + marker + marker + text.substring(start)
            return TextEdit(inserted, start + marker.length, start + marker.length)
        }
        val result = text.substring(0, start) + marker + text.substring(start, end) + marker + text.substring(end)
        return TextEdit(result, start + marker.length, end + marker.length)
    }

    /** Sets [prefix] ("# ", "## ", "- ") on the line of the cursor; the same prefix again turns it back to body text. */
    fun toggleBlock(edit: TextEdit, prefix: String): TextEdit {
        val text = edit.text
        val lineStart = text.lastIndexOf('\n', (edit.start - 1).coerceAtLeast(0)).let { if (edit.start == 0) 0 else it + 1 }
        val current = BLOCK_PREFIXES.firstOrNull { text.startsWith(it, lineStart) }.orEmpty()
        val next = if (current == prefix) "" else prefix
        val result = text.substring(0, lineStart) + next + text.substring(lineStart + current.length)
        val shift = next.length - current.length
        return TextEdit(result, (edit.start + shift).coerceAtLeast(lineStart), (edit.end + shift).coerceAtLeast(lineStart))
    }

    private fun isBoldMarker(text: String, start: Int, end: Int) =
        start >= 2 && text.startsWith("**", start - 2) && text.startsWith("**", end)

    private fun wordAt(text: String, offset: Int): Pair<Int, Int> {
        var start = offset
        var end = offset
        while (start > 0 && text[start - 1].isLetterOrDigit()) start--
        while (end < text.length && text[end].isLetterOrDigit()) end++
        return start to end
    }

    private val BLOCK_PREFIXES = listOf("## ", "# ", "- ")
}
