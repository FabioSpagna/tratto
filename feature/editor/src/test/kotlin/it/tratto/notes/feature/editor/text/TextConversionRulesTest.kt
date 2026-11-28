package it.tratto.notes.feature.editor.text

import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextConversionRulesTest {
    private val page = PageId.new()

    /** A handwritten "word": a zig-zag of the given height, with constant pressure. */
    private fun word(x: Float, y: Float, height: Float, pressure: Float = 0.5f): List<Stroke> {
        val xs = FloatArray(8) { x + it * 10f }
        val ys = FloatArray(8) { if (it % 2 == 0) y else y + height }
        return listOf(Stroke(StrokeId.new(), page, ToolType.BALLPOINT, 0, 2f, StrokePoints(xs, ys, LongArray(8) { it * 8L }, FloatArray(8) { pressure }), 0L))
    }

    private fun trainedProfile() = HandwritingProfile().apply { repeat(5) { i -> classify(word(10f, 100f + i * 60f, 40f)) } }

    @Test
    fun `usual size is body text, only much bigger writing is a heading`() {
        val profile = trainedProfile()
        assertEquals(LineStyle(), profile.classify(word(10f, 500f, 52f)))
        assertEquals(2, profile.classify(word(10f, 600f, 72f)).heading)
        assertEquals(1, profile.classify(word(10f, 700f, 100f)).heading)
    }

    @Test
    fun `harder pressure than usual is bold`() {
        val profile = trainedProfile()
        assertEquals(LineStyle(bold = true), profile.classify(word(10f, 500f, 40f, pressure = 0.8f)))
        assertEquals(LineStyle(), profile.classify(word(10f, 560f, 40f, pressure = 0.55f)))
    }

    @Test
    fun `markdown of styled lines`() {
        val b = Bounds(0f, 0f, 10f, 10f)
        assertEquals("# Titolo", TextPlacement.markdownOf(ConvertedLine("Titolo", b, LineStyle(heading = 1))))
        assertEquals("**forte**", TextPlacement.markdownOf(ConvertedLine("forte", b, LineStyle(bold = true))))
        assertEquals("- latte", TextPlacement.markdownOf(ConvertedLine("-latte", b, LineStyle())))
        assertEquals(
            "# Spesa\n- latte\n- pane e burro",
            TextPlacement.join(
                listOf(
                    ConvertedLine("Spesa", b, LineStyle(heading = 1)),
                    ConvertedLine("- latte", b, LineStyle()),
                    ConvertedLine("- pane e burro", b, LineStyle()),
                ),
            ),
        )
        assertEquals("una riga che continua", TextPlacement.join(listOf(ConvertedLine("una riga", b, LineStyle()), ConvertedLine("che continua", b, LineStyle()))))
    }

    @Test
    fun `next handwritten line continues the paragraph, far below starts a new one`() {
        val box = TextBox(TextBoxId.new(), page, 10f, 100f, 400f, "prima riga")
        val height: (TextBox) -> Float = { 28f }
        val below = ConvertedLine("seconda", Bounds(12f, 150f, 200f, 185f), LineStyle())
        assertEquals(Continuation(box, " "), TextPlacement.continuation(listOf(box), below, "seconda", height))
        val heading = ConvertedLine("Titolo", Bounds(12f, 150f, 200f, 185f), LineStyle(heading = 2))
        assertEquals(Continuation(box, "\n"), TextPlacement.continuation(listOf(box), heading, "## Titolo", height))
        val far = ConvertedLine("lontano", Bounds(12f, 400f, 200f, 435f), LineStyle())
        assertNull(TextPlacement.continuation(listOf(box), far, "lontano", height))
    }

    @Test
    fun `bold and heading toggles`() {
        assertEquals(TextEdit("a **bc** d", 4, 6), MarkdownEditing.toggleInline(TextEdit("a bc d", 2, 4), "**"))
        assertEquals(TextEdit("a bc d", 2, 4), MarkdownEditing.toggleInline(TextEdit("a **bc** d", 4, 6), "**"))
        assertEquals(TextEdit("x\n# yz", 5, 5), MarkdownEditing.toggleBlock(TextEdit("x\nyz", 3, 3), "# "))
        assertEquals(TextEdit("x\nyz", 3, 3), MarkdownEditing.toggleBlock(TextEdit("x\n# yz", 5, 5), "# "))
        assertEquals(TextEdit("- yz", 3, 3), MarkdownEditing.toggleBlock(TextEdit("# yz", 3, 3), "- "))
    }
}

class DrawingFilterTest {
    private val page = PageId.new()
    private val usual = 40f

    private fun stroke(xs: FloatArray, ys: FloatArray) =
        Stroke(StrokeId.new(), page, ToolType.BALLPOINT, 0, 2f, StrokePoints(xs, ys, LongArray(xs.size) { it * 8L }), 0L)

    private fun word(x: Float, y: Float) = stroke(FloatArray(8) { x + it * 10f }, FloatArray(8) { if (it % 2 == 0) y else y + 30f })

    private fun box(x: Float, y: Float, w: Float, h: Float) =
        stroke(floatArrayOf(x, x + w, x + w, x, x), floatArrayOf(y, y, y + h, y + h, y + 1f))

    @Test
    fun `plain writing is all text`() {
        val words = listOf(word(10f, 100f), word(100f, 100f))
        assertEquals(words, DrawingFilter.split(words, words, usual).text)
    }

    @Test
    fun `box, arrow and very tall strokes are drawings, with the label inside the box`() {
        val frame = box(10f, 300f, 300f, 160f)
        val label = word(40f, 360f)
        val arrow = stroke(floatArrayOf(400f, 700f), floatArrayOf(380f, 385f))
        val tall = stroke(floatArrayOf(800f, 810f, 820f), floatArrayOf(100f, 400f, 120f))
        val farText = word(10f, 700f)
        val all = listOf(frame, label, arrow, tall, farText)
        val split = DrawingFilter.split(all, all, usual)
        assertEquals(listOf(farText), split.text)
        assertEquals(4, split.drawing.size)
    }

    @Test
    fun `writing added later inside an existing drawing stays ink`() {
        val frame = box(10f, 300f, 300f, 160f)
        val label = word(40f, 360f)
        assertEquals(emptyList<Stroke>(), DrawingFilter.split(listOf(label), listOf(frame, label), usual).text)
    }
}
