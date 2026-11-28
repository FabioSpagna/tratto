package it.tratto.notes.core.model

/** Styles of the small markdown subset used by text boxes. */
enum class MdStyle { BOLD, ITALIC, HEADING1, HEADING2, BULLET, MARKUP }

/** A style applied to the character range [start, end) of a string. */
data class MdSpan(val start: Int, val end: Int, val style: MdStyle)

/** Text ready to display: markers removed, bullets shown as "•", with its styles. */
data class StyledText(val text: String, val spans: List<MdSpan>)

/**
 * Markdown subset of typed text: `# ` and `## ` headings, `- ` bullets, `**bold**` and `*italic*`.
 * [spans] keeps the source as it is (markers marked [MdStyle.MARKUP]) for live styling while editing;
 * [render] removes the markers for the page and the PDF; [plain] is the text for search and snippets.
 */
object Markdown {

    const val BULLET = '•'

    fun spans(source: String): List<MdSpan> {
        val spans = ArrayList<MdSpan>()
        var lineStart = 0
        while (lineStart <= source.length) {
            val lineEnd = source.indexOf('\n', lineStart).let { if (it < 0) source.length else it }
            lineSpans(source, lineStart, lineEnd, spans)
            lineStart = lineEnd + 1
        }
        return spans
    }

    fun render(source: String): StyledText {
        val spans = spans(source)
        val bullets = spans.filter { it.style == MdStyle.BULLET }.mapTo(HashSet()) { it.start }
        val hidden = BooleanArray(source.length)
        spans.filter { it.style == MdStyle.MARKUP && it.start !in bullets }
            .forEach { s -> for (i in s.start until s.end) hidden[i] = true }
        val newIndex = IntArray(source.length + 1)
        val text = StringBuilder(source.length)
        for (i in source.indices) {
            newIndex[i] = text.length
            when {
                hidden[i] -> Unit
                i in bullets -> text.append(BULLET) // "- " and "• " have the same length
                else -> text.append(source[i])
            }
        }
        newIndex[source.length] = text.length
        val visible = spans.filter { it.style != MdStyle.MARKUP }
            .map { MdSpan(newIndex[it.start], newIndex[it.end], it.style) }
            .filter { it.end > it.start }
        return StyledText(text.toString(), visible)
    }

    /** The source shown while editing: same length and offsets, bullets drawn as "•". */
    fun editingText(source: String): String {
        val chars = source.toCharArray()
        spans(source).filter { it.style == MdStyle.BULLET }.forEach { chars[it.start] = BULLET }
        return String(chars)
    }

    fun plain(source: String): String = render(source).text

    /**
     * [source] without what is shown at [shown] (offsets in the rendered text, as laid out on the page) and the
     * space after it (or before it, at the end of a line); markers left empty ("****", "# ") go too.
     */
    fun removeShown(source: String, shown: IntRange): String {
        val sourceOf = IntArray(source.length)
        val spans = spans(source)
        val bullets = spans.filter { it.style == MdStyle.BULLET }.mapTo(HashSet()) { it.start }
        val hidden = BooleanArray(source.length)
        spans.filter { it.style == MdStyle.MARKUP && it.start !in bullets }.forEach { s -> for (i in s.start until s.end) hidden[i] = true }
        var count = 0
        for (i in source.indices) if (!hidden[i]) sourceOf[count++] = i
        if (shown.first < 0 || shown.last >= count) return source
        var start = sourceOf[shown.first]
        var end = sourceOf[shown.last] + 1
        when {
            end < source.length && source[end] == ' ' -> end++
            start > 0 && source[start - 1] == ' ' -> start--
        }
        return source.removeRange(start, end).replace(EMPTY_MARKERS, "").replace(DOUBLE_SPACE, " ").trim()
    }

    private val EMPTY_MARKERS = Regex("\\*\\*\\s*\\*\\*|(?m)^#{1,2} *$")
    private val DOUBLE_SPACE = Regex(" {2,}")

    fun bold(text: String) = "**$text**"

    fun heading(level: Int, text: String) = "#".repeat(level) + " " + text

    private fun lineSpans(source: String, start: Int, end: Int, out: MutableList<MdSpan>) {
        var contentStart = start
        val line = source.substring(start, end)
        when {
            line.startsWith("## ") -> {
                out += MdSpan(start, start + 3, MdStyle.MARKUP)
                out += MdSpan(start, end, MdStyle.HEADING2)
                contentStart = start + 3
            }
            line.startsWith("# ") -> {
                out += MdSpan(start, start + 2, MdStyle.MARKUP)
                out += MdSpan(start, end, MdStyle.HEADING1)
                contentStart = start + 2
            }
            line.startsWith("- ") || line.startsWith("* ") -> {
                out += MdSpan(start, start + 2, MdStyle.MARKUP)
                out += MdSpan(start, end, MdStyle.BULLET)
                contentStart = start + 2
            }
        }
        inlineSpans(source, contentStart, end, out)
    }

    /** `**bold**` first, then `*italic*` outside bold markers; unmatched markers stay plain text. */
    private fun inlineSpans(source: String, start: Int, end: Int, out: MutableList<MdSpan>) {
        val used = BooleanArray(end - start)
        var i = start
        while (i < end - 1) {
            if (source.startsWith("**", i)) {
                val close = source.indexOf("**", i + 2).takeIf { it in (i + 3)..(end - 2) }
                if (close != null) {
                    out += MdSpan(i, i + 2, MdStyle.MARKUP)
                    out += MdSpan(i, close + 2, MdStyle.BOLD)
                    out += MdSpan(close, close + 2, MdStyle.MARKUP)
                    for (k in i until close + 2) used[k - start] = true
                    i = close + 2
                    continue
                }
            }
            i++
        }
        i = start
        while (i < end) {
            // Like CommonMark: "*" opens only before a non-space and closes only after one ("2 * 3" stays text).
            if (source[i] == '*' && !used[i - start] && i + 1 < end && !source[i + 1].isWhitespace()) {
                var close = i + 2
                while (close < end && (source[close] != '*' || used[close - start] || source[close - 1].isWhitespace())) close++
                if (close < end) {
                    out += MdSpan(i, i + 1, MdStyle.MARKUP)
                    out += MdSpan(i, close + 1, MdStyle.ITALIC)
                    out += MdSpan(close, close + 1, MdStyle.MARKUP)
                    i = close + 1
                    continue
                }
            }
            i++
        }
    }
}
