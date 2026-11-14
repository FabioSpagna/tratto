package it.tratto.notes.feature.editor

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.feature.editor.document.EraserMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorViewModelEdgeCasesTest {
    @get:org.junit.Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel() }
    private val pages get() = vm.state.value.document.pages

    @Test
    fun undo_targetsTheLastEditedPage() {
        val first = line(pages[0].id, 0f, 50f, 10f)
        val second = line(pages[1].id, 0f, 50f, 10f)
        vm.addStroke(first)
        vm.addStroke(second)
        assertEquals(pages[1].id, vm.state.value.activePageId)

        vm.undo()
        assertTrue(vm.state.value.document.strokesOf(pages[1].id).isEmpty())
        assertEquals(listOf(first).map { it.id }, vm.state.value.document.strokesOf(pages[0].id).map { it.id })
    }

    @Test
    fun eraseCallsOutsideASession_areIgnored() {
        val stroke = line(pages[0].id, 0f, 50f, 10f)
        vm.addStroke(stroke)
        vm.eraseAt(EraserCircle(20f, 10f, 5f))
        vm.endErase()
        assertEquals(listOf(stroke).map { it.id }, vm.state.value.document.strokesOf(pages[0].id).map { it.id })
        assertTrue(vm.state.value.canUndo)
    }

    @Test
    fun cancelledEraseGestureWithoutHits_leavesNoHistoryEntry() {
        vm.addStroke(line(pages[0].id, 0f, 50f, 10f))
        vm.beginErase(pages[0].id)
        vm.eraseAt(EraserCircle(500f, 900f, 5f))
        vm.endErase() // what InkCanvasView.cancelStylusGesture() calls on ACTION_CANCEL
        vm.undo()
        assertTrue("the only undo step is the stroke", vm.state.value.document.strokesOf(pages[0].id).isEmpty())
        assertFalse(vm.state.value.canUndo)
    }

    @Test
    fun emptyEraseGestureOnAnotherPage_keepsUndoOfTheEditedPage() {
        // Touching the eraser on an empty page changes nothing, so it must not move the undo target away.
        vm.addStroke(line(pages[0].id, 0f, 50f, 10f))
        vm.beginErase(pages[1].id)
        vm.endErase()
        assertTrue("undo must still be available for the page just written", vm.state.value.canUndo)
    }

    @Test
    fun wholeStrokeEraseGesture_undoRestoresZOrder() {
        val a = line(pages[0].id, 0f, 100f, 10f)
        val b = line(pages[0].id, 0f, 100f, 50f)
        val c = line(pages[0].id, 0f, 100f, 90f)
        listOf(a, b, c).forEach(vm::addStroke)
        vm.selectEraserMode(EraserMode.WHOLE_STROKE)
        vm.beginErase(pages[0].id)
        vm.eraseAt(EraserCircle(50f, 50f, 3f))
        vm.endErase()
        assertEquals(listOf(a, c).map { it.id }, vm.state.value.document.strokesOf(pages[0].id).map { it.id })

        vm.undo()
        assertEquals("undo must put the stroke back in its stacking position", listOf(a, b, c).map { it.id }, vm.state.value.document.strokesOf(pages[0].id).map { it.id })
    }

    @Test
    fun writingOnEachNewLastPage_keepsAppending() {
        repeat(3) { vm.addStroke(line(pages.last().id, 0f, 10f, 10f)) }
        assertEquals(INITIAL_PAGES + 3, pages.size)
        assertTrue(pages.map { it.id }.toSet().size == pages.size)
    }

    @Test
    fun redoIsClearedByANewStrokeOnTheSamePage() {
        vm.addStroke(line(pages[0].id, 0f, 10f, 10f))
        vm.undo()
        assertTrue(vm.state.value.canRedo)
        vm.addStroke(line(pages[0].id, 0f, 10f, 20f))
        assertFalse(vm.state.value.canRedo)
    }

    @Test
    fun partialEraseThenUndoRedo_roundTrips() {
        val original = line(pages[0].id, 0f, 100f, 10f, size = 0f)
        vm.addStroke(original)
        vm.selectEraserMode(EraserMode.PARTIAL)
        vm.beginErase(pages[0].id)
        vm.eraseAt(EraserCircle(50f, 10f, 3f))
        vm.endErase()
        val erased = vm.state.value.document.strokesOf(pages[0].id)
        assertEquals(2, erased.size)

        vm.undo()
        assertEquals(listOf(original).map { it.id }, vm.state.value.document.strokesOf(pages[0].id).map { it.id })
        vm.redo()
        assertEquals(erased, vm.state.value.document.strokesOf(pages[0].id))
    }
}
