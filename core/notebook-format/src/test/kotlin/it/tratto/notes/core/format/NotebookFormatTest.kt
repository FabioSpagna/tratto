package it.tratto.notes.core.format

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookFormatTest {
    private val page = PageId.new()

    private fun stroke(tool: ToolType = ToolType.BALLPOINT, color: Int = 0xFF1F4FB5.toInt(), z: Double = 3.0) = Stroke(
        id = StrokeId.new(),
        pageId = page,
        tool = tool,
        colorArgb = color,
        size = 4.5f,
        points = StrokePoints(
            xs = floatArrayOf(100f, 103.5f, 110.2f),
            ys = floatArrayOf(200f, 201f, 199.9f),
            timesMillis = longArrayOf(0, 8, 17),
            pressures = floatArrayOf(0.2f, 0.55f, 0.9f),
            tilts = floatArrayOf(0.3f, 0.31f, 0.32f),
        ),
        createdAtMillis = 1_764_331_200_000,
        z = z,
    )

    @Test
    fun svg_roundTrip_keepsEverythingTrattoNeeds() {
        val strokes = listOf(stroke(z = 2.0), stroke(ToolType.HIGHLIGHTER, 0x59F5D90A, z = 1.0), stroke(z = 5.0))
        val back = PageSvg.decode(PageSvg.encode(1000f, 1414f, strokes), page)
        assertEquals(strokes.sortedBy { it.z }.map { it.id }, back.map { it.id })
        back.zip(strokes.sortedBy { it.z }).forEach { (b, s) ->
            assertEquals(s.tool, b.tool)
            assertEquals(s.colorArgb, b.colorArgb)
            assertEquals(s.size, b.size, 0f)
            assertEquals(s.z, b.z, 0.0)
            assertEquals(s.createdAtMillis, b.createdAtMillis)
            assertArrayEquals(s.points.xs, b.points.xs, 0.051f) // codec precision: 0.1 unit
            assertArrayEquals(s.points.pressures, b.points.pressures, 0.001f)
            assertArrayEquals(s.points.tilts, b.points.tilts, 0.002f)
        }
    }

    @Test
    fun svgFromAnotherProgram_isReadAsInk_sameIdsEveryTime() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1414">
            <path id="path12" d="M10,20 l5 5 h10 v-3 C 1 1 2 2 40 40 Z" style="stroke:#ff0000;stroke-width:3px;fill:none"/>
            <polyline points="1,1 2,2 3,3" stroke="blue" stroke-width="2" fill="none"/>
            <path d="M 0 0 L 5 5" fill="#000" stroke="none"/>
        </svg>"""
        val strokes = PageSvg.decode(svg, page)
        assertEquals(2, strokes.size)
        val red = strokes.first { it.colorArgb == 0xFFFF0000.toInt() }
        assertEquals(3f, red.size, 0f)
        assertEquals(listOf(10f, 15f, 25f, 25f, 40f, 10f), red.points.xs.toList())
        assertEquals(ToolType.FINELINER, red.tool)
        assertEquals(strokes.map { it.id }, PageSvg.decode(svg, page).map { it.id })
    }

    @Test
    fun markdown_roundTrip_keepsPositionDoubtsAndSources() {
        val boxes = listOf(
            TextBox(TextBoxId.new(), page, 120f, 184.5f, 640f, "## Riunione lunedì\nore 10 in sala B", 24f),
            TextBox(
                TextBoxId.new(), page, 120f, 420f, 640f, "la cosa nuova", 24f,
                doubts = mapOf("cosa" to listOf("casa", "cassa")), sourceStrokeIds = listOf(StrokeId.new(), StrokeId.new()),
            ),
        )
        assertEquals(boxes, PageMarkdown.decode(PageMarkdown.encode(boxes), page, 1000f))
    }

    @Test
    fun markdownEditedByHand_textAfterACommentStays_newTextGoesToTheBottom() {
        val box = TextBox(TextBoxId.new(), page, 120f, 184.5f, 640f, "prima riga", 24f)
        val edited = "Appunto scritto sul PC\n\n" + PageMarkdown.encode(listOf(box)).replace("prima riga", "prima riga\nseconda riga aggiunta")
        val back = PageMarkdown.decode(edited, page, 1000f)
        assertEquals("prima riga\nseconda riga aggiunta", back.first { it.id == box.id }.text)
        val added = back.single { it.id != box.id }
        assertEquals("Appunto scritto sul PC", added.text)
        assertTrue(added.y > box.y)
        assertEquals(added.id, PageMarkdown.decode(edited, page, 1000f).single { it.id != box.id }.id)
    }

    @Test
    fun notebookJson_roundTrip_andIgnoresUnknownFields() {
        val meta = NotebookMeta(id = "0190c1f2-0000-7000-8000-000000000001", title = "Riunione", cover = "#2F3E5C",
            pages = listOf(PageEntry("0190c1f2-0000-7000-8000-000000000002", NotebookJson.pageFile("0190c1f2-0000-7000-8000-000000000002"))))
        assertEquals(meta, NotebookJson.decode(NotebookJson.encode(meta)))
        assertEquals("page-0190c1f2", meta.pages.single().file)
        val handMade = NotebookJson.decode("""{"title":"Lista","color":"red","pages":[{"file":"spesa"}]}""")!!
        assertNull(handMade.id)
        assertEquals("spesa", handMade.pages.single().file)
        assertNull(NotebookJson.decode("""{"format":99,"title":"x"}"""))
    }
}
