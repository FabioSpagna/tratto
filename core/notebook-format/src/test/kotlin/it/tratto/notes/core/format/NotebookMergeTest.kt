package it.tratto.notes.core.format

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookMergeTest {
    private val page = PageId.new()
    private fun s(z: Double) = Stroke(StrokeId.new(), page, ToolType.BALLPOINT, 0, 2f, StrokePoints(floatArrayOf(0f), floatArrayOf(0f), longArrayOf(0)), 0L, z)
    private fun box(text: String, id: TextBoxId = TextBoxId.new()) = TextBox(id, page, 10f, 10f, 300f, text)

    @Test
    fun strokes_writtenOnBothDevicesAreAdded_deletionsOnEitherSideAreKept() {
        val a = s(1.0); val b = s(2.0); val c = s(3.0)
        val base = listOf(a, b, c)
        val local = listOf(a, c, s(4.0).also { }) // b erased here, one new stroke
        val newRemote = s(5.0)
        val remote = listOf(a, b, newRemote) // c erased there, one new stroke
        val merged = NotebookMerge.strokes(base, local, remote)
        assertEquals(listOf(a.id, local[2].id, newRemote.id), merged.map { it.id })
        assertEquals(setOf(b.id, c.id), NotebookMerge.deletedStrokes(base, merged))
    }

    @Test
    fun boxes_oneSideChanged_wins_bothChanged_keepsBoth() {
        val id1 = TextBoxId.new(); val id2 = TextBoxId.new(); val id3 = TextBoxId.new()
        val base = listOf(box("uno", id1), box("due", id2), box("tre", id3))
        val local = listOf(box("uno modificato qui", id1), box("due", id2), box("tre qui", id3))
        val remote = listOf(box("uno", id1), box("due là", id2), box("tre là", id3))
        val merged = NotebookMerge.boxes(base, local, remote)
        assertEquals("uno modificato qui", merged.first { it.id == id1 }.text)
        assertEquals("due là", merged.first { it.id == id2 }.text)
        assertEquals("tre qui", merged.first { it.id == id3 }.text)
        assertTrue(merged.any { it.text == "⚠ tre là" })
        assertEquals(merged, NotebookMerge.boxes(base, local, remote)) // deterministic
    }

    @Test
    fun boxes_deletedOnOneSide_unlessChangedOnTheOther() {
        val gone = TextBoxId.new(); val kept = TextBoxId.new()
        val base = listOf(box("via", gone), box("resta", kept))
        val local = listOf(box("resta cambiato", kept)) // "via" deleted here
        val remote = listOf(box("via", gone)) // "resta" deleted there, but changed here
        val merged = NotebookMerge.boxes(base, local, remote)
        assertEquals(listOf("resta cambiato"), merged.map { it.text })
    }

    @Test
    fun meta_titleFromTheSideThatChangedIt_pagesFromBoth() {
        val base = NotebookMeta(id = "n", title = "Riunione", pages = listOf(PageEntry("1", "p1"), PageEntry("2", "p2")))
        val local = base.copy(pages = base.pages + PageEntry("3", "p3"))
        val remote = base.copy(title = "Riunione lunedì", pages = listOf(PageEntry("1", "p1"))) // p2 removed there
        val merged = NotebookMerge.meta(base, local, remote)
        assertEquals("Riunione lunedì", merged.title)
        assertEquals(listOf("p1", "p3"), merged.pages.map { it.file })
    }
}
