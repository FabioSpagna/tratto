package it.tratto.notes.feature.editor

import it.tratto.notes.core.recognition.ModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecognitionFlowTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val recognizer by lazy { FakeRecognizer(result = "teorema") }
    private val vm by lazy { newViewModel(recognizer = recognizer) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    @Test
    fun lassoConvertInsert_replacesHandwritingWithTextBox() {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        assertNotNull(vm.state.value.selection)

        vm.convertSelection()
        assertEquals("teorema", vm.state.value.conversion?.text)

        vm.insertConversion("teorema di Pitagora", replaceHandwriting = true)
        val state = vm.state.value
        assertEquals("teorema di Pitagora", state.document.textBoxesOf(page).single().text)
        assertTrue(state.document.strokesOf(page).isEmpty())
        assertNull(state.selection)

        vm.undo() // the handwriting comes back
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
    }

    @Test
    fun convertWithoutModel_asksForDownloadThenConverts() {
        recognizer.modelState.value = ModelState.Absent
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
        assertTrue(vm.state.value.askModelDownload)
        assertNull(vm.state.value.conversion)

        vm.confirmModelDownload()
        assertEquals(1, recognizer.downloads)
        assertNotNull(vm.state.value.conversion)
    }

    @Test
    fun lassoAroundNothing_selectsNothing() {
        vm.addStroke(line(page, 500f, 600f, 900f))
        vm.onLasso(page, square)
        assertNull(vm.state.value.selection)
    }
}
