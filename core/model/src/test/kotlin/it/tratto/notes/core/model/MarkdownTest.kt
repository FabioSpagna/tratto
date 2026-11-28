package it.tratto.notes.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    @Test
    fun `plain text has no styles`() {
        assertEquals(StyledText("ciao mondo", emptyList()), Markdown.render("ciao mondo"))
    }

    @Test
    fun `bold markers are removed and the word is bold`() {
        val styled = Markdown.render("una **parola** forte")
        assertEquals("una parola forte", styled.text)
        assertEquals(listOf(MdSpan(4, 10, MdStyle.BOLD)), styled.spans)
    }

    @Test
    fun `italic inside a line`() {
        val styled = Markdown.render("a *b* c")
        assertEquals("a b c", styled.text)
        assertEquals(listOf(MdSpan(2, 3, MdStyle.ITALIC)), styled.spans)
    }

    @Test
    fun `headings on their own lines`() {
        val styled = Markdown.render("# Titolo\n## Sotto\ntesto")
        assertEquals("Titolo\nSotto\ntesto", styled.text)
        assertEquals(listOf(MdSpan(0, 6, MdStyle.HEADING1), MdSpan(7, 12, MdStyle.HEADING2)), styled.spans)
    }

    @Test
    fun `bullets are drawn as dots`() {
        val styled = Markdown.render("- uno\n- **due**")
        assertEquals("• uno\n• due", styled.text)
        assertTrue(MdSpan(6, 11, MdStyle.BULLET) in styled.spans)
        assertTrue(MdSpan(8, 11, MdStyle.BOLD) in styled.spans)
    }

    @Test
    fun `unmatched markers stay as text`() {
        assertEquals("2 * 3 = 6 **", Markdown.plain("2 * 3 = 6 **"))
    }

    @Test
    fun `editing text keeps offsets`() {
        val source = "- **a**"
        assertEquals("• **a**", Markdown.editingText(source))
        assertTrue(MdSpan(2, 4, MdStyle.MARKUP) in Markdown.spans(source))
    }
}
