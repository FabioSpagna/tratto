package it.tratto.notes.feature.editor.text

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.Markdown
import it.tratto.notes.core.model.TextBox
import kotlin.math.abs

/** A recognized handwritten line: its text, where it was written, how it should look and the words worth checking. */
data class ConvertedLine(val text: String, val bounds: Bounds, val style: LineStyle, val doubts: Map<String, List<String>> = emptyMap())

/** Where converted text goes: appended to [box] after [separator] (same paragraph or next line). */
data class Continuation(val box: TextBox, val separator: String)

/**
 * Turns converted lines into markdown paragraphs placed where they were written: lines written one under the
 * other flow into the same paragraph (text reflows to the box width), headings and bullets keep their own line,
 * and a bigger gap starts a new paragraph.
 */
object TextPlacement {

    fun markdownOf(line: ConvertedLine): String {
        val text = line.text.trim()
        return when {
            line.style.heading > 0 -> Markdown.heading(line.style.heading, text)
            BULLET.matches(text) -> "- " + BULLET.find(text)!!.groupValues[1].let { if (line.style.bold) Markdown.bold(it) else it }
            line.style.bold -> Markdown.bold(text)
            else -> text
        }
    }

    /** Lines of one conversion as one markdown text. */
    fun join(lines: List<ConvertedLine>): String {
        val out = StringBuilder()
        lines.forEach { line ->
            val md = markdownOf(line)
            if (out.isNotEmpty()) out.append(separator(out.toString(), md))
            out.append(md)
        }
        return out.toString()
    }

    /**
     * The paragraph [first] continues, if any: on the same row to the right of the box's last line, or on the
     * next handwritten line, roughly left-aligned with it. [heightOf] is the laid-out height of a box.
     */
    fun continuation(boxes: List<TextBox>, first: ConvertedLine, firstMarkdown: String, heightOf: (TextBox) -> Float): Continuation? {
        val b = first.bounds
        return boxes.mapNotNull { box ->
            val bottom = box.y + heightOf(box)
            val lastLine = box.fontSize * LINE_SPACING * headingScale(box.text.substringAfterLast('\n'))
            val sameRow = b.minY < bottom && b.maxY >= bottom - lastLine && b.minX >= box.x
            val nextRow = b.minY >= bottom - lastLine / 2 && b.minY - bottom <= MAX_LINE_GAP &&
                abs(b.minX - box.x) <= box.fontSize * MAX_INDENT
            when {
                sameRow -> box to if (isBlock(firstMarkdown)) "\n" else " "
                nextRow -> box to separator(box.text, firstMarkdown)
                else -> null
            }
        }.maxByOrNull { (box, _) -> box.y + heightOf(box) }?.let { (box, sep) -> Continuation(box, sep) }
    }

    /** Body lines continue the paragraph; headings and bullets (before or after) start their own line. */
    private fun separator(previous: String, next: String): String {
        val last = previous.substringAfterLast('\n')
        return if (isBlock(last) || isBlock(next)) "\n" else " "
    }

    private fun isBlock(line: String) = line.startsWith("#") || line.startsWith("- ")

    private fun headingScale(line: String) = when {
        line.startsWith("## ") -> 1.3f
        line.startsWith("# ") -> 1.6f
        else -> 1f
    }

    /** A handwritten dash or dot followed by words: "- milk", "•milk". */
    private val BULLET = Regex("^[-•·]\\s*(\\p{L}.*)$")
    private const val LINE_SPACING = 1.15f
    private const val MAX_LINE_GAP = 1.6f * HandwritingProfile.DEFAULT_LINE_HEIGHT
    private const val MAX_INDENT = 6f
}
