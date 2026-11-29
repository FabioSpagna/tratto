package it.tratto.notes.core.format

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Ruling
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * A page's typed text as Markdown (docs/SYNC.md). Each text box is introduced by an invisible comment with its
 * position, size and doubtful words; the text that follows, up to the next comment, is the box's text. Text with
 * no comment before it (a file written by hand) becomes new boxes at the bottom of the page.
 */
object PageMarkdown {
    private val BOX = Regex("""<!--\s*tratto:box\s+(.*?)\s*-->""")

    fun encode(boxes: List<TextBox>): String = buildString {
        boxes.sortedWith(compareBy({ it.y }, { it.x })).forEach { box ->
            if (isNotEmpty()) appendLine()
            val attrs = buildList {
                add("id=${box.id.value}")
                add("x=${box.x}")
                add("y=${box.y}")
                add("w=${box.width}")
                add("size=${box.fontSize}")
                if (box.doubts.isNotEmpty()) add("doubts=" + enc(box.doubts.entries.joinToString("\n") { (w, alts) -> (listOf(w) + alts).joinToString("\t") }))
                if (box.sourceStrokeIds.isNotEmpty()) add("sources=" + box.sourceStrokeIds.joinToString(",") { it.value.toString() })
            }
            appendLine("<!-- tratto:box ${attrs.joinToString(" ")} -->")
            appendLine(box.text)
        }
    }

    /**
     * The boxes of [markdown] on [pageId]. Untagged text gets ids derived from its content and position, so that
     * reading the same file twice gives the same boxes.
     */
    fun decode(markdown: String, pageId: PageId, pageWidth: Float): List<TextBox> {
        val matches = BOX.findAll(markdown).toList()
        val boxes = mutableListOf<TextBox>()
        // Text before the first comment: written by hand.
        val head = markdown.substring(0, matches.firstOrNull()?.range?.first ?: markdown.length)
        matches.forEachIndexed { i, match ->
            val end = matches.getOrNull(i + 1)?.range?.first ?: markdown.length
            val text = markdown.substring(match.range.last + 1, end).trimBlankLines()
            boxOf(match.groupValues[1], text, pageId)?.let(boxes::add)
        }
        head.trimBlankLines().takeIf { it.isNotBlank() }?.let { text ->
            val bottom = boxes.maxOfOrNull { it.y + estimatedHeight(it) } ?: Ruling.TOP
            boxes += TextBox(
                id = TextBoxId(UUID.nameUUIDFromBytes("${pageId.value}/head/$text".toByteArray())),
                pageId = pageId,
                x = MARGIN,
                y = Ruling.boxTopFor(bottom + Ruling.SPACING, TextBox.DEFAULT_FONT_SIZE),
                width = pageWidth - 2 * MARGIN,
                text = text,
            )
        }
        return boxes
    }

    private fun boxOf(attributes: String, text: String, pageId: PageId): TextBox? {
        val attrs = attributes.split(Regex("\\s+")).mapNotNull { it.split('=', limit = 2).takeIf { kv -> kv.size == 2 } }.associate { it[0] to it[1] }
        val id = runCatching { UUID.fromString(attrs["id"]) }.getOrNull() ?: return null
        return TextBox(
            id = TextBoxId(id),
            pageId = pageId,
            x = attrs["x"]?.toFloatOrNull() ?: MARGIN,
            y = attrs["y"]?.toFloatOrNull() ?: Ruling.TOP,
            width = attrs["w"]?.toFloatOrNull() ?: DEFAULT_WIDTH,
            text = text,
            fontSize = attrs["size"]?.toFloatOrNull() ?: TextBox.DEFAULT_FONT_SIZE,
            doubts = attrs["doubts"]?.let(::dec)?.lines()?.mapNotNull { line -> line.split('\t').takeIf { it.size > 1 }?.let { it[0] to it.drop(1) } }
                ?.toMap().orEmpty(),
            sourceStrokeIds = attrs["sources"]?.split(',')?.mapNotNull { runCatching { StrokeId(UUID.fromString(it)) }.getOrNull() }.orEmpty(),
        )
    }

    /** Rows of a box (one per line of text, at least one): enough to place hand-written text below it. */
    private fun estimatedHeight(box: TextBox) = Ruling.SPACING * (box.text.count { it == '\n' } + 1)

    private fun String.trimBlankLines() = lines().dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.joinToString("\n")

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun dec(s: String) = URLDecoder.decode(s, Charsets.UTF_8)

    private const val MARGIN = 60f
    private const val DEFAULT_WIDTH = 880f
}
