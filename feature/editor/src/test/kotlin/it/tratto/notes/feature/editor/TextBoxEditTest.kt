package it.tratto.notes.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TextBoxEditTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val vm by lazy { newViewModel(recognizer = FakeRecognizer(result = "appunti")) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    private fun convertedBox() = run {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
        vm.state.value.document.textBoxesOf(page).single()
    }

    @Test
    fun inPlaceEdit_isSavedOnTapElsewhere_andUndoable() {
        val box = convertedBox()
        vm.onTextBoxTapped(box.id)
        vm.onTextDraftChange("appunti di fisica")
        vm.onEmptyTap()
        assertEquals("appunti di fisica", vm.state.value.document.textBoxesOf(page).single().text)

        vm.undo()
        assertEquals("appunti", vm.state.value.document.textBoxesOf(page).single().text)
    }

    @Test
    fun emptyText_deletesTheBox() {
        val box = convertedBox()
        vm.onTextBoxTapped(box.id)
        vm.onTextDraftChange("  ")
        vm.finishTextEditing()
        assertTrue(vm.state.value.document.textBoxesOf(page).isEmpty())
    }

    @Test
    fun eraser_removesTextBox_andUndoBringsItBack() {
        val box = convertedBox()
        vm.beginErase(page)
        vm.erasePiece(box.id, 0..6) // "appunti"
        vm.endErase()
        assertTrue(vm.state.value.document.textBoxesOf(page).isEmpty())

        vm.undo()
        assertEquals(box.id, vm.state.value.document.textBoxesOf(page).single().id)
    }
}
