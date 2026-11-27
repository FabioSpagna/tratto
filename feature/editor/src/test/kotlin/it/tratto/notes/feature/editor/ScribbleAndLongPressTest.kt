package it.tratto.notes.feature.editor

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScribbleAndLongPressTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel(recognizer = FakeRecognizer(result = "riunione lunedì")) }
    private val page get() = vm.state.value.document.pages.first().id

    /** A "word": a zigzag 40 units tall between x 100 and 200. */
    private fun word() = line(page, 100f, 200f, 0f).let { s ->
        s.copy(points = StrokePoints(s.points.xs, FloatArray(s.points.size) { if (it % 2 == 0) 200f else 240f }, s.points.timesMillis))
    }

    @Test
    fun scribbleErasesWordsAndTypedPieces_inOneUndoableStep() {
        val ink = word()
        vm.addStroke(ink)
        vm.addStroke(line(page, 10f, 100f, 500f))
        vm.onLasso(page, floatArrayOf(0f, 480f, 200f, 480f, 200f, 520f, 0f, 520f))
        vm.convertSelection()
        val box = vm.state.value.document.textBoxesOf(page).single()

        vm.eraseScribbled(page, setOf(ink.id), mapOf(box.id to listOf(0..7))) // "riunione"
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty())
        assertEquals("lunedì", vm.state.value.document.textBoxesOf(page).single().text)
        assertEquals(2, vm.state.value.erased?.words)

        vm.undoErase()
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
        assertEquals("riunione lunedì", vm.state.value.document.textBoxesOf(page).single().text)
        assertNull(vm.state.value.erased)
    }

    @Test
    fun scribbleOverNothing_changesNothing() {
        vm.eraseScribbled(page, emptySet(), emptyMap())
        assertNull(vm.state.value.erased)
        assertTrue(!vm.state.value.canUndo)
    }

    @Test
    fun longPressSelectsTheLineUnderTheFinger() {
        vm.addStroke(word())
        vm.onLongPress(page, 150f, 220f)
        assertNotNull(vm.state.value.selection)
        vm.clearSelection()
        vm.onLongPress(page, 600f, 900f)
        assertTrue(vm.state.value.selection == null)
    }
}
