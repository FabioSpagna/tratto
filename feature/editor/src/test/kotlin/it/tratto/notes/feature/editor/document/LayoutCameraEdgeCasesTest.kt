package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import it.tratto.notes.feature.editor.line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutCameraEdgeCasesTest {
    private val docWidth = Page.A4_WIDTH

    @Test
    fun emptyLayout_isSafe() {
        val layout = DocumentLayout(emptyList())
        assertEquals(0f, layout.width, 0f)
        assertEquals(0f, layout.height, 0f)
        assertEquals(-1, layout.pageIndexAt(10f))
        assertTrue(layout.visiblePages(0f, 1000f).isEmpty())
    }

    @Test
    fun pageIndexAt_aboveFirstPage_isFirstPage() {
        val layout = DocumentLayout(List(2) { Page(PageId.new()) })
        assertEquals(0, layout.pageIndexAt(-500f))
    }

    @Test
    fun visiblePages_outsideDocument_isEmpty() {
        val layout = DocumentLayout(List(2) { Page(PageId.new()) })
        assertTrue(layout.visiblePages(1e6f, 1e6f + 800f).isEmpty())
        assertTrue(layout.visiblePages(-900f, -100f).isEmpty())
    }

    @Test
    fun rotation_keepsZoomAndFitWidthFraming() {
        val camera = Camera()
        listOf(800 to 1280, 1280 to 800, 2560 to 1600).forEach { (w, h) ->
            val clamped = camera.clamped(w, h, docWidth, 3 * Page.A4_HEIGHT)
            assertEquals(1f, clamped.zoom, 0f)
            assertEquals(-Camera.MARGIN, clamped.left, 1e-2f)
            assertEquals(-Camera.MARGIN, clamped.top, 1e-2f)
        }
    }

    @Test
    fun clamped_documentShorterThanView_pinsToTop() {
        val clamped = Camera(top = 500f).clamped(1064, 4000, docWidth, documentHeight = 1414f)
        assertEquals(-Camera.MARGIN, clamped.top, 1e-3f)
    }

    @Test
    fun zoomBy_atLimit_keepsFocusFixed() {
        val viewWidth = 1064
        val camera = Camera(zoom = 5f, left = 100f, top = 200f)
        val zoomed = camera.zoomBy(10f, focusX = 300f, focusY = 400f, viewWidth, docWidth)
        assertEquals(Camera.MAX_ZOOM, zoomed.zoom, 1e-4f)
        val before = camera.top + 400f / camera.scale(viewWidth, docWidth)
        val after = zoomed.top + 400f / zoomed.scale(viewWidth, docWidth)
        assertEquals(before, after, 1e-3f)
    }

    @Test
    fun panBy_movesOppositeToFingerInWorldUnits() {
        val camera = Camera(zoom = 2f, left = 0f, top = 0f)
        val scale = camera.scale(1064, docWidth)
        val panned = camera.panBy(dxPx = 100f, dyPx = -50f, scale = scale)
        assertEquals(-100f / scale, panned.left, 1e-4f)
        assertEquals(50f / scale, panned.top, 1e-4f)
    }

    @Test
    fun eraseSession_pieceCreatedAndErasedAgain_leavesNoTrace() {
        var doc = EditorDocument.blank(1)
        val page = doc.pages[0].id
        val original = line(page, 0f, 100f, 10f, size = 0f)
        doc = doc.apply(Edit(page, emptyList(), listOf(original)))
        val session = EraseSession(page, EraserMode.PARTIAL, doc.strokesOf(page)) { 0L }
        session.eraseAt(doc.strokesOf(page), EraserCircle(50f, 10f, 3f))?.let { doc = doc.apply(it) }
        // erase the whole right piece
        session.eraseAt(doc.strokesOf(page), EraserCircle(80f, 10f, 40f))?.let { doc = doc.apply(it) }
        val edit = session.toEdit(doc.strokesOf(page))
        assertEquals(listOf(original), edit.removed)
        assertEquals(doc.strokesOf(page), edit.added)
        assertEquals(1, edit.added.size)
    }

    @Test
    fun apply_removingUnknownStroke_isHarmless() {
        val doc = EditorDocument.blank(1)
        val page = doc.pages[0].id
        val ghost = line(page, 0f, 10f, 10f)
        val result = doc.apply(Edit(page, removed = listOf(ghost), added = emptyList()))
        assertTrue(result.strokesOf(page).isEmpty())
    }
}
