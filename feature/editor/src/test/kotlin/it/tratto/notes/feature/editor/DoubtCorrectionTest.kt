package it.tratto.notes.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DoubtCorrectionTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val corrector = FakeCorrector(doubts = mapOf("cosa" to listOf("casa", "cassa")))
    private val content = FakeContentRepository(INITIAL_PAGES)
    private val vm by lazy { newViewModel(content = content, recognizer = FakeRecognizer(result = "la cosa nuova"), corrector = corrector) }
    private val page get() = vm.state.value.document.pages.first().id
    private val square = floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f)

    private fun convertedBox() = run {
        vm.addStroke(line(page, 10f, 100f, 50f))
        vm.onLasso(page, square)
        vm.convertSelection()
        vm.state.value.document.textBoxesOf(page).single()
    }

    @Test
    fun conversion_keepsDoubtsAndHandwritingSource() {
        val box = convertedBox()
        assertEquals(listOf("casa", "cassa"), box.doubts["cosa"])
        assertEquals(1, box.sourceStrokeIds.size)
    }

    @Test
    fun choosingAnAlternative_replacesTheWord_learnsIt_andIsUndoable() {
        val box = convertedBox()
        vm.onWordTapped(box.id, "cosa", 0)
        assertEquals(listOf("casa", "cassa"), vm.state.value.doubt?.alternatives)

        vm.chooseAlternative("casa")
        val fixed = vm.state.value.document.textBoxesOf(page).single()
        assertEquals("la casa nuova", fixed.text)
        assertTrue(fixed.doubts.isEmpty())
        assertNull(vm.state.value.doubt)
        assertEquals(listOf("cosa" to "casa"), corrector.corrections)

        vm.undo()
        assertEquals("la cosa nuova", vm.state.value.document.textBoxesOf(page).single().text)
    }

    @Test
    fun keep_removesTheUnderline_andLearnsTheWord() {
        val box = convertedBox()
        vm.onWordTapped(box.id, "cosa", 0)
        vm.keepDoubtWord()
        val kept = vm.state.value.document.textBoxesOf(page).single()
        assertEquals("la cosa nuova", kept.text)
        assertTrue(kept.doubts.isEmpty())
        assertTrue("cosa" in corrector.learned)
    }

    @Test
    fun backToInk_replacesTheTextWithTheHandwriting_andUndoBringsTheTextBack() {
        val box = convertedBox()
        val original = box.sourceStrokeIds.single()
        vm.onWordTapped(box.id, "cosa", 0)
        vm.restoreHandwriting()
        assertTrue(vm.state.value.document.textBoxesOf(page).isEmpty())
        assertEquals(listOf(original), vm.state.value.document.strokesOf(page).map { it.id })

        vm.undo()
        assertEquals(box.id, vm.state.value.document.textBoxesOf(page).single().id)
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty())
    }

    @Test
    fun editingByHand_remembersReplacedWords_andDropsStaleDoubts() {
        val box = convertedBox()
        vm.onTextBoxTapped(box.id)
        vm.onTextDraftChange("la casa nuova")
        vm.finishTextEditing()
        assertEquals(listOf("cosa" to "casa"), corrector.corrections)
        assertTrue(vm.state.value.document.textBoxesOf(page).single().doubts.isEmpty())
    }

    @Test
    fun autoConvert_showsTheLiveReadingRightAfterAStroke_andClearsItOnConversion() {
        val auto = newViewModel(content = content, recognizer = FakeRecognizer(result = "riunione"), settings = FakeSettings(auto = true))
        val page = auto.state.value.document.pages.first().id
        auto.addStroke(written(page, 10f, 60f, 50f))
        mainDispatcher.dispatcher.scheduler.advanceTimeBy(200)
        mainDispatcher.dispatcher.scheduler.runCurrent()
        assertEquals("riunione", auto.state.value.livePreview?.text)

        mainDispatcher.dispatcher.scheduler.advanceTimeBy(5_000)
        mainDispatcher.dispatcher.scheduler.runCurrent()
        assertNull(auto.state.value.livePreview)
    }

    @Test
    fun aiReview_fixesDoubtfulWordsWithThePageInMind_andOffersTheOriginalBack() {
        corrector.reviewPicks = mapOf("cosa" to "casa")
        val box = convertedBox()
        assertEquals("la casa nuova", box.text)
        assertEquals(mapOf("casa" to listOf("cosa")), box.doubts)
        assertEquals("la cosa nuova", corrector.reviewedPages.single())
    }

    @Test
    fun aiReview_confirmingAWord_removesItsUnderline() {
        corrector.reviewPicks = mapOf("cosa" to "cosa")
        val box = convertedBox()
        assertEquals("la cosa nuova", box.text)
        assertTrue(box.doubts.isEmpty())
    }

    @Test
    fun twoLinesThroughATypedWord_deleteIt_oneLineDoesNot() {
        convertedBox() // "la cosa nuova" at (10, 50), 13.2 units per character
        vm.addStroke(line(page, 45f, 107f, 62f))
        assertEquals("la cosa nuova", vm.state.value.document.textBoxesOf(page).single().text)
        assertEquals(1, vm.state.value.document.strokesOf(page).size) // the first line is ink for now

        vm.addStroke(line(page, 45f, 107f, 64f))
        assertEquals("la nuova", vm.state.value.document.textBoxesOf(page).single().text)
        assertTrue(vm.state.value.document.strokesOf(page).isEmpty())

        vm.undo()
        assertEquals("la cosa nuova", vm.state.value.document.textBoxesOf(page).single().text)
    }

    @Test
    fun anyWord_offersSuggestions_andEditSelectsIt() {
        corrector.suggestions = listOf("nuove", "nuovo")
        val box = convertedBox()
        vm.onWordTapped(box.id, "nuova", 0)
        assertEquals(listOf("nuove", "nuovo"), vm.state.value.doubt?.alternatives)
        assertEquals(false, vm.state.value.doubt?.doubtful)

        vm.editWord()
        assertEquals(8..12, vm.state.value.textSelection)
        assertEquals(box.id, vm.state.value.editingTextBox?.id)
    }

    @Test
    fun eraser_removesOnlyTheWordsItGoesOver_andUndoBringsThemBack() {
        val box = convertedBox()
        vm.beginErase(page)
        vm.erasePiece(box.id, 3..6) // "cosa"
        assertEquals("la nuova", vm.state.value.document.textBoxesOf(page).single().text) // at once
        vm.erasePiece(box.id, 3..7) // "nuova" in "la nuova"
        vm.endErase()
        assertEquals("la", vm.state.value.document.textBoxesOf(page).single().text)

        vm.undo()
        assertEquals("la cosa nuova", vm.state.value.document.textBoxesOf(page).single().text)
    }

    @Test
    fun tapOnEmptyPaper_closesTheMenu() {
        val box = convertedBox()
        vm.onWordTapped(box.id, "cosa", 0)
        vm.onEmptyTap()
        assertNull(vm.state.value.doubt)
    }
}
