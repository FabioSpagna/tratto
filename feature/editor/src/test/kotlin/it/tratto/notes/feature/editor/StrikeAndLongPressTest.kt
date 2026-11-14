package it.tratto.notes.feature.editor

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StrikeAndLongPressTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel() }
    private val page get() = vm.state.value.document.pages.first().id

    /** A "word": a zigzag 40 units tall between x 100 and 200. */
    private fun word() = line(page, 100f, 200f, 0f).let { s ->
        s.copy(points = StrokePoints(s.points.xs, FloatArray(s.points.size) { if (it % 2 == 0) 200f else 240f }, s.points.timesMillis))
    }

    @Test
    fun strikeThroughDeletesTheWord_underlineIsKept() {
        vm.addStroke(word())
        vm.addStroke(line(page, 90f, 210f, 245f)) // underline: drawn
        assertEquals(2, vm.state.value.document.strokesOf(page).size)

        vm.addStroke(line(page, 90f, 210f, 220f)) // through the middle: deletes the word, not drawn
        val left = vm.state.value.document.strokesOf(page)
        assertEquals(1, left.size)
        assertEquals(245f, left.single().points.ys.first(), 0.01f)

        vm.undo()
        assertEquals(2, vm.state.value.document.strokesOf(page).size)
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
