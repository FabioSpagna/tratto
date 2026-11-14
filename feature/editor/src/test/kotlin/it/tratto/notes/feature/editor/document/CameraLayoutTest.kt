package it.tratto.notes.feature.editor.document

import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageId
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraTest {
    private val docWidth = 1000f
    private val viewWidth = 1064 // 1000 + 2 * 32 margin → scale 1 at zoom 1

    @Test
    fun scale_fitsPageWidthAtZoomOne() {
        assertEquals(1f, Camera().scale(viewWidth, docWidth), 1e-4f)
    }

    @Test
    fun zoomBy_keepsFocusPointFixed() {
        val camera = Camera(zoom = 1f, left = 0f, top = 100f)
        val zoomed = camera.zoomBy(2f, focusX = 200f, focusY = 300f, viewWidth, docWidth)
        val before = camera.left + 200f / camera.scale(viewWidth, docWidth)
        val after = zoomed.left + 200f / zoomed.scale(viewWidth, docWidth)
        assertEquals(before, after, 1e-3f)
        assertEquals(2f, zoomed.zoom, 1e-4f)
    }

    @Test
    fun zoomBy_isClamped() {
        assertEquals(Camera.MAX_ZOOM, Camera().zoomBy(100f, 0f, 0f, viewWidth, docWidth).zoom, 1e-4f)
        assertEquals(Camera.MIN_ZOOM, Camera().zoomBy(0.001f, 0f, 0f, viewWidth, docWidth).zoom, 1e-4f)
    }

    @Test
    fun clamped_preventsScrollingPastDocument() {
        val far = Camera(zoom = 1f, left = 0f, top = 99_999f)
        val clamped = far.clamped(viewWidth, 800, docWidth, documentHeight = 3000f)
        assertEquals(3000f + Camera.MARGIN - 800f, clamped.top, 1e-3f)
        assertEquals(-Camera.MARGIN, Camera(top = -500f).clamped(viewWidth, 800, docWidth, 3000f).top, 1e-3f)
    }

    @Test
    fun clamped_zoomedOutDocumentIsCentred() {
        val camera = Camera(zoom = 0.5f, left = 123f).clamped(viewWidth, 800, docWidth, 3000f)
        val visibleW = viewWidth / camera.scale(viewWidth, docWidth)
        assertEquals(docWidth / 2, camera.left + visibleW / 2, 1e-3f)
    }
}

class DocumentLayoutTest {
    private val layout = DocumentLayout(List(3) { Page(PageId.new()) })

    @Test
    fun pagesAreStackedWithGap() {
        assertEquals(Page.A4_HEIGHT + DocumentLayout.GAP, layout.pageTop(1), 1e-3f)
        assertEquals(3 * Page.A4_HEIGHT + 2 * DocumentLayout.GAP, layout.height, 1e-3f)
    }

    @Test
    fun pageIndexAt_mapsGapsToNearestPage() {
        assertEquals(0, layout.pageIndexAt(10f))
        assertEquals(0, layout.pageIndexAt(Page.A4_HEIGHT + 10f))
        assertEquals(1, layout.pageIndexAt(Page.A4_HEIGHT + DocumentLayout.GAP - 10f))
        assertEquals(2, layout.pageIndexAt(1e9f))
    }

    @Test
    fun visiblePages_returnsIntersectingRange() {
        assertEquals(0..1, layout.visiblePages(1000f, 1600f))
        assertEquals(2..2, layout.visiblePages(3000f, 3100f))
    }
}
