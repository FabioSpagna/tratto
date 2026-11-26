package it.tratto.notes.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AutoConvertTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val recognizer by lazy { FakeRecognizer(result = "ciao") }
    private val vm by lazy { newViewModel(recognizer = recognizer, settings = FakeSettings(auto = true)) }
    private val page get() = vm.state.value.document.pages.first().id

    private fun idle() = mainDispatcher.dispatcher.scheduler.advanceUntilIdle()

    @Test
    fun strokesBecomeTextAfterThePause_andSameLineIsMerged() {
        vm.addStroke(written(page, 10f, 100f, 50f))
        assertEquals(1, vm.state.value.document.strokesOf(page).size) // not yet: still writing
        idle()
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty())
        assertEquals("ciao", vm.state.value.document.textBoxesOf(page).single().text)

        vm.addStroke(written(page, 300f, 400f, 50f)) // continues the same line
        idle()
        assertEquals("ciao ciao", vm.state.value.document.textBoxesOf(page).single().text)

        vm.undo() // back to the first word, second handwriting restored
        assertEquals("ciao", vm.state.value.document.textBoxesOf(page).single().text)
        assertEquals(1, vm.state.value.document.strokesOf(page).size)
    }

    @Test
    fun newLineFarBelow_startsANewTextBox() {
        vm.addStroke(written(page, 10f, 100f, 50f))
        idle()
        vm.addStroke(written(page, 10f, 100f, 600f))
        idle()
        assertEquals(2, vm.state.value.document.textBoxesOf(page).size)
    }
}
