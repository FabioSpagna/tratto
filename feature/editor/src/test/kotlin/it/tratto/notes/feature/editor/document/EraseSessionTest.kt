package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.feature.editor.line
import it.tratto.notes.feature.editor.written
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EraseSessionTest {
    private var document = EditorDocument.blank(1)
    private val page = document.pages[0].id

    private fun erase(session: EraseSession, x: Float, y: Float, r: Float = 3f) {
        session.eraseAt(document.strokesOf(page), EraserCircle(x, y, r))?.let { document = document.apply(it) }
    }

    @Test
    fun wholeStroke_removesTouchedStrokesOnly() {
        val hit = line(page, 0f, 100f, 10f)
        val miss = line(page, 0f, 100f, 50f)
        document = document.apply(Edit(page, emptyList(), listOf(hit, miss)))
        val session = EraseSession(page, EraserMode.WHOLE_STROKE) { 0L }
        erase(session, 50f, 10f)
        assertEquals(listOf(miss), document.strokesOf(page))
        val edit = session.toEdit(document.strokesOf(page))
        assertEquals(listOf(hit), edit.removed)
        assertTrue(edit.added.isEmpty())
    }

    @Test
    fun word_removesTheWholeWordTouched() {
        val word = listOf(written(page, 100f, 120f, 200f), written(page, 124f, 160f, 200f))
        val other = written(page, 220f, 300f, 200f)
        document = document.apply(Edit(page, emptyList(), word + other))
        val session = EraseSession(page, EraserMode.WORD) { 0L }
        erase(session, 104f, 201f)
        assertEquals(listOf(other), document.strokesOf(page))
        assertEquals(word.toSet(), session.toEdit(document.strokesOf(page)).removed.toSet())
    }

    @Test
    fun partial_gestureBecomesOneEditThatUndoesCleanly() {
        val original = line(page, 0f, 100f, 10f, size = 0f)
        document = document.apply(Edit(page, emptyList(), listOf(original)))
        val before = document
        val session = EraseSession(page, EraserMode.PARTIAL) { 0L }
        erase(session, 30f, 10f) // cuts in two
        erase(session, 70f, 10f) // cuts the right piece again
        val pieces = document.strokesOf(page)
        assertEquals(3, pieces.size)

        val edit = session.toEdit(pieces)
        assertEquals(listOf(original), edit.removed) // intermediate pieces leave no trace
        assertEquals(pieces, edit.added)
        assertEquals(before.strokesOf(page), document.apply(edit.inverse()).strokesOf(page))
    }

    @Test
    fun eraseAt_nothingTouched_returnsNull() {
        document = document.apply(Edit(page, emptyList(), listOf(line(page, 0f, 100f, 10f))))
        val session = EraseSession(page, EraserMode.PARTIAL) { 0L }
        assertNull(session.eraseAt(document.strokesOf(page), EraserCircle(50f, 80f, 3f)))
        assertTrue(session.toEdit(document.strokesOf(page)).isEmpty)
    }
}
