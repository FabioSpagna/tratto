package it.tratto.notes.feature.editor

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PenCorrectionTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val recognizer = FakeRecognizer(result = "la cosa nuova")
    private val vm by lazy { newViewModel(recognizer = recognizer) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    private fun idle() = mainDispatcher.dispatcher.scheduler.advanceUntilIdle()

    /** "la cosa nuova" at (10, 50), 24 units tall, 13.2 units per character. */
    private fun convertedBox() {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
    }

    private fun text() = vm.state.value.document.textBoxesOf(page).single().text

    @Test
    fun writingOverAWord_replacesItAfterAPause_undoable() {
        convertedBox()
        recognizer.result = "casa"
        vm.addStroke(written(page, 55f, 95f, 52f)) // over "cosa"
        assertEquals("la cosa nuova", text()) // still writing
        idle()
        assertEquals("la casa nuova", text())
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty())

        vm.undo()
        assertEquals("la cosa nuova", text())
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
    }

    @Test
    fun caretBetweenWords_insertsWhatIsWrittenNext() {
        convertedBox()
        val caret = line(page, 38f, 48f, 80f).copy(
            points = StrokePoints(
                floatArrayOf(38f, 40f, 42f, 43f, 44f, 46f, 48f),
                floatArrayOf(80f, 74f, 68f, 62f, 68f, 74f, 80f),
                LongArray(7) { it * 8L },
            ),
        )
        vm.addStroke(caret)
        recognizer.result = "bella"
        vm.addStroke(written(page, 30f, 70f, 15f)) // just above the caret
        idle()
        assertEquals("la bella cosa nuova", text())
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty()) // caret gone too
    }

    @Test
    fun straightLineOverText_staysInk() {
        convertedBox()
        vm.addStroke(line(page, 45f, 107f, 62f))
        idle()
        assertEquals("la cosa nuova", text())
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
    }
}
