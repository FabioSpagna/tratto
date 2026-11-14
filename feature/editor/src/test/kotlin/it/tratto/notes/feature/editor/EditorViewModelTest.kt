package it.tratto.notes.feature.editor

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.document.EraserMode
import it.tratto.notes.feature.editor.tools.EditorTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorViewModelTest {
    @get:org.junit.Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel() }
    private val firstPage get() = vm.state.value.document.pages[0].id

    @Test
    fun addStroke_thenUndoRedo() {
        val stroke = line(firstPage, 0f, 50f, 10f)
        vm.addStroke(stroke)
        assertEquals(listOf(stroke).map { it.id }, vm.state.value.document.strokesOf(firstPage).map { it.id })
        assertTrue(vm.state.value.canUndo)

        vm.undo()
        assertTrue(vm.state.value.document.strokesOf(firstPage).isEmpty())
        assertTrue(vm.state.value.canRedo)

        vm.redo()
        assertEquals(listOf(stroke).map { it.id }, vm.state.value.document.strokesOf(firstPage).map { it.id })
    }

    @Test
    fun writingOnLastPage_appendsANewPage() {
        val pages = vm.state.value.document.pages
        vm.addStroke(line(pages.first().id, 0f, 10f, 10f))
        assertEquals(INITIAL_PAGES, vm.state.value.document.pages.size)
        vm.addStroke(line(pages.last().id, 0f, 10f, 10f))
        assertEquals(INITIAL_PAGES + 1, vm.state.value.document.pages.size)
    }

    @Test
    fun eraseGesture_isUndoneInOneStep() {
        vm.addStroke(line(firstPage, 0f, 100f, 10f, size = 0f))
        vm.selectEraserMode(EraserMode.PARTIAL)
        vm.beginErase(firstPage)
        vm.eraseAt(EraserCircle(30f, 10f, 3f))
        vm.eraseAt(EraserCircle(70f, 10f, 3f))
        vm.endErase()
        assertEquals(3, vm.state.value.document.strokesOf(firstPage).size)

        vm.undo()
        assertEquals(1, vm.state.value.document.strokesOf(firstPage).size)
    }

    @Test
    fun eachToolRemembersItsOwnColorAndSize() {
        vm.selectColor(ToolType.MARKER, 0xFFC2362F.toInt())
        vm.selectSize(ToolType.MARKER, 4)
        vm.selectTool(EditorTool.Draw(ToolType.FINELINER))
        val tools = vm.state.value.tools
        assertEquals(0xFFC2362F.toInt(), tools.settingOf(ToolType.MARKER).colorArgb)
        assertEquals(4, tools.settingOf(ToolType.MARKER).sizeIndex)
        assertEquals(1, tools.settingOf(ToolType.FINELINER).sizeIndex)
    }

    @Test
    fun toggleEraser_switchesBackToLastDrawTool() {
        vm.selectTool(EditorTool.Draw(ToolType.MARKER))
        vm.toggleEraser()
        assertEquals(EditorTool.Eraser, vm.state.value.tools.tool)
        vm.toggleEraser()
        assertEquals(EditorTool.Draw(ToolType.MARKER), vm.state.value.tools.tool)
    }

    @Test
    fun eraserKeepsLastDrawToolForPanels() {
        vm.selectTool(EditorTool.Draw(ToolType.HIGHLIGHTER))
        vm.selectTool(EditorTool.Eraser)
        assertEquals(ToolType.HIGHLIGHTER, vm.state.value.tools.drawType)
        assertFalse(vm.state.value.tools.tool is EditorTool.Draw)
    }
}
