package it.tratto.notes.feature.editor

import it.tratto.notes.core.recognition.ModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecognitionFlowTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val recognizer by lazy { FakeRecognizer(result = "teoerma") }
    private val vm by lazy { newViewModel(recognizer = recognizer) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    @Test
    fun convert_replacesHandwritingWithCorrectedText_andUndoBringsItBack() {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        assertNotNull(vm.state.value.selection)

        vm.convertSelection()
        val state = vm.state.value
        assertEquals("teorema", state.document.textBoxesOf(page).single().text) // spell-corrected
        assertTrue(state.document.strokesOf(page).isEmpty())
        assertNull(state.selection)

        vm.undo()
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
        assertTrue(vm.state.value.document.textBoxesOf(page).isEmpty())

        vm.redo()
        assertEquals(1, vm.state.value.document.textBoxesOf(page).size)
    }

    @Test
    fun convertWithoutModel_asksForDownloadThenConverts() {
        recognizer.modelState.value = ModelState.Absent
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
        assertTrue(vm.state.value.askModelDownload)

        vm.confirmModelDownload()
        assertEquals(1, recognizer.downloads)
        assertEquals(1, vm.state.value.document.textBoxesOf(page).size)
    }

    @Test
    fun autoConvertWithoutModel_offersDownloadOnFirstStrokeOnly() {
        recognizer.modelState.value = ModelState.Absent
        vm.setAutoConvert(true)
        vm.dismissModelDownload()

        vm.addStroke(line(page, 10f, 100f, 50f))
        assertTrue(vm.state.value.askModelDownload)

        vm.dismissModelDownload()
        vm.addStroke(line(page, 10f, 100f, 80f))
        assertFalse(vm.state.value.askModelDownload) // declined: not asked again while writing
    }

    @Test
    fun nothingRecognized_showsMessageAndKeepsHandwriting() {
        recognizer.result = ""
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
        assertEquals(EditorMessage.NOTHING_RECOGNIZED, vm.state.value.message)
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
    }

    @Test
    fun lassoAroundNothing_selectsNothing() {
        vm.addStroke(line(page, 500f, 600f, 900f))
        vm.onLasso(page, square)
        assertNull(vm.state.value.selection)
    }
}
