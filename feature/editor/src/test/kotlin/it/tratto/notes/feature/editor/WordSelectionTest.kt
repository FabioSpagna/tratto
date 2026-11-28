package it.tratto.notes.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WordSelectionTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel() }
    private val page get() = vm.state.value.document.pages.first().id

    /** Two words on a first line, one on a second line. */
    private fun writeThreeWords() = listOf(
        written(page, 100f, 160f, 200f),
        written(page, 220f, 300f, 200f),
        written(page, 100f, 180f, 300f),
    ).onEach(vm::addStroke)

    @Test
    fun longPressSelectsOneWord_handleExtendsAcrossLines() {
        val (first, second, third) = writeThreeWords()
        assertTrue(vm.hasWordAt(page, 130f, 215f))
        assertTrue(vm.onLongPress(page, 130f, 215f))
        assertEquals(setOf(first.id), vm.state.value.selection?.strokeIds)
        assertEquals(0 to 0, vm.state.value.selection?.words?.let { it.first to it.last })

        vm.dragSelectionHandle(start = false, x = 150f, y = 320f) // to the word on the next line
        vm.endHandleDrag()
        assertEquals(setOf(first.id, second.id, third.id), vm.state.value.selection?.strokeIds)
        assertEquals(3, vm.state.value.selection?.words?.areas?.size)

        vm.dragSelectionHandle(start = true, x = 250f, y = 210f) // start handle onto the second word
        vm.endHandleDrag()
        assertEquals(setOf(second.id, third.id), vm.state.value.selection?.strokeIds)
    }

    @Test
    fun longPressOnEmptyPaper_selectsNothing() {
        writeThreeWords()
        assertFalse(vm.hasWordAt(page, 600f, 900f))
        assertFalse(vm.onLongPress(page, 600f, 900f))
        assertNull(vm.state.value.selection)
    }

    @Test
    fun movingTheSelection_isOneUndoableEdit() {
        val (first) = writeThreeWords()
        vm.onLongPress(page, 130f, 215f)
        vm.moveSelection(50f, 400f)
        val moved = vm.state.value.document.strokesOf(page).single { it.id in vm.state.value.selection!!.strokeIds }
        assertEquals(first.points.xs.first() + 50f, moved.points.xs.first(), 0.01f)
        assertEquals(first.points.ys.first() + 400f, moved.points.ys.first(), 0.01f)
        assertTrue(vm.state.value.document.strokesOf(page).none { it.id == first.id })

        vm.undo()
        assertTrue(vm.state.value.document.strokesOf(page).any { it.id == first.id })
        assertEquals(3, vm.state.value.document.strokesOf(page).size)
    }
}
