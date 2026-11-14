package it.tratto.notes.feature.editor.document

import it.tratto.notes.feature.editor.line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentTest {
    private val doc = EditorDocument.blank(2)
    private val page = doc.pages[0].id

    @Test
    fun apply_addsOnTopInOrder() {
        val a = line(page, 0f, 50f, 10f)
        val b = line(page, 0f, 50f, 20f)
        val result = doc.apply(Edit(page, emptyList(), listOf(a))).apply(Edit(page, emptyList(), listOf(b)))
        assertEquals(listOf(a, b), result.strokesOf(page))
    }

    @Test
    fun apply_replacementKeepsZOrderOfRemovedStroke() {
        val a = line(page, 0f, 50f, 10f, z = 1.0)
        val b = line(page, 0f, 50f, 20f, z = 2.0)
        val c = line(page, 0f, 50f, 30f, z = 3.0)
        val pieceA = line(page, 0f, 20f, 20f, z = 2.0)
        val pieceB = line(page, 30f, 50f, 20f, z = 2.5)
        val start = doc.apply(Edit(page, emptyList(), listOf(a, b, c)))
        val result = start.apply(Edit(page, removed = listOf(b), added = listOf(pieceA, pieceB)))
        assertEquals(listOf(a, pieceA, pieceB, c), result.strokesOf(page))
    }

    @Test
    fun apply_inverseRestoresDocument() {
        val a = line(page, 0f, 50f, 10f)
        val edit = Edit(page, emptyList(), listOf(a))
        assertTrue(doc.apply(edit).apply(edit.inverse()).strokesOf(page).isEmpty())
    }

    @Test
    fun withPageAppended_addsBlankPage() {
        assertEquals(3, doc.withPageAppended().pages.size)
    }
}

class UndoHistoryTest {
    private val doc = EditorDocument.blank(2)
    private val p1 = doc.pages[0].id
    private val p2 = doc.pages[1].id

    @Test
    fun undoRedo_arePerPage() {
        val history = UndoHistory()
        val e1 = Edit(p1, emptyList(), listOf(line(p1, 0f, 10f, 0f)))
        val e2 = Edit(p2, emptyList(), listOf(line(p2, 0f, 10f, 0f)))
        history.record(e1)
        history.record(e2)

        assertEquals(e1.inverse(), history.undo(p1))
        assertFalse(history.canUndo(p1))
        assertTrue(history.canUndo(p2))
        assertEquals(e1, history.redo(p1))
        assertNull(history.redo(p1))
    }

    @Test
    fun record_clearsRedoOfThatPageOnly() {
        val history = UndoHistory()
        history.record(Edit(p1, emptyList(), listOf(line(p1, 0f, 10f, 0f))))
        history.record(Edit(p2, emptyList(), listOf(line(p2, 0f, 10f, 0f))))
        history.undo(p1)
        history.undo(p2)
        history.record(Edit(p1, emptyList(), listOf(line(p1, 0f, 10f, 5f))))
        assertFalse(history.canRedo(p1))
        assertTrue(history.canRedo(p2))
    }

    @Test
    fun unlimitedDepth() {
        val history = UndoHistory()
        repeat(5_000) { history.record(Edit(p1, emptyList(), listOf(line(p1, 0f, 10f, it.toFloat())))) }
        var count = 0
        while (history.undo(p1) != null) count++
        assertEquals(5_000, count)
    }
}
