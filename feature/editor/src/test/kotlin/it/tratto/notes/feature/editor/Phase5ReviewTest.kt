package it.tratto.notes.feature.editor

import it.tratto.notes.core.model.StrokePoints
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Edge cases found in the phase 5 review: state kept across edits that change the page under it. */
class Phase5ReviewTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val recognizer = FakeRecognizer(result = "la cosa nuova")
    private val vm by lazy { newViewModel(recognizer = recognizer) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    private fun idle() = mainDispatcher.dispatcher.scheduler.advanceUntilIdle()

    @Test
    fun handleDrag_afterUndoRemovedASelectedWord_doesNotCrash() {
        listOf(
            written(page, 100f, 160f, 200f),
            written(page, 220f, 300f, 200f),
            written(page, 100f, 180f, 300f),
        ).forEach(vm::addStroke)
        vm.onLongPress(page, 130f, 315f) // third word: range 2..2
        vm.undo() // the third word is gone, the selection still says 2..2
        vm.dragSelectionHandle(start = true, x = 130f, y = 215f)
        vm.endHandleDrag()
    }

    @Test
    fun caretInsertion_afterTheBoxGotShorter_doesNotCrash() {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection() // "la cosa nuova" at (10, 50)
        val box = vm.state.value.document.textBoxesOf(page).single()
        val caret = line(page, 186f, 196f, 80f).copy(
            points = StrokePoints(
                floatArrayOf(186f, 188f, 190f, 191f, 192f, 194f, 196f),
                floatArrayOf(80f, 74f, 68f, 62f, 68f, 74f, 80f),
                LongArray(7) { it * 8L },
            ),
        )
        vm.addStroke(caret) // after "nuova": insertion index 13
        vm.eraseWords(page, emptySet(), mapOf(box.id to listOf(3..6))) // "cosa" erased meanwhile
        recognizer.result = "bella"
        vm.addStroke(written(page, 180f, 220f, 15f))
        val crashes = mutableListOf<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashes += e }
        try {
            idle()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertEquals(emptyList<Throwable>(), crashes) // on the device this kills the app
    }
}
