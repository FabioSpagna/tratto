package it.tratto.notes.feature.editor.document

/**
 * Viewport over the document. [zoom] is relative to "fit page width" (1 = page width fills the view minus margins),
 * so the view keeps the same framing after rotation or window resize. [left]/[top] are the world coordinates of
 * the view's top-left corner.
 */
data class Camera(val zoom: Float = 1f, val left: Float = -MARGIN, val top: Float = -MARGIN) {

    fun scale(viewWidth: Int, documentWidth: Float): Float =
        viewWidth / (documentWidth + 2 * MARGIN) * zoom

    fun panBy(dxPx: Float, dyPx: Float, scale: Float) = copy(left = left - dxPx / scale, top = top - dyPx / scale)

    /** Zooms by [factor] keeping the world point under the screen focus fixed. */
    fun zoomBy(factor: Float, focusX: Float, focusY: Float, viewWidth: Int, documentWidth: Float): Camera {
        val oldScale = scale(viewWidth, documentWidth)
        val newZoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val newScale = oldScale * newZoom / zoom
        val focusWorldX = left + focusX / oldScale
        val focusWorldY = top + focusY / oldScale
        return Camera(newZoom, focusWorldX - focusX / newScale, focusWorldY - focusY / newScale)
    }

    /**
     * Keeps some document always visible: no scrolling into empty space beyond the margins. The vertical range is
     * [contentTop, contentTop + documentHeight] (one page when pages are turned one at a time).
     */
    fun clamped(viewWidth: Int, viewHeight: Int, documentWidth: Float, documentHeight: Float, contentTop: Float = 0f): Camera {
        val scale = scale(viewWidth, documentWidth)
        val visibleW = viewWidth / scale
        val visibleH = viewHeight / scale
        val newLeft = if (visibleW >= documentWidth + 2 * MARGIN) {
            (documentWidth - visibleW) / 2 // narrower than the view: centre horizontally
        } else {
            left.coerceIn(-MARGIN, documentWidth + MARGIN - visibleW)
        }
        val maxTop = (documentHeight + MARGIN - visibleH).coerceAtLeast(-MARGIN)
        return copy(left = newLeft, top = contentTop + (top - contentTop).coerceIn(-MARGIN, maxTop))
    }

    companion object {
        const val MARGIN = 32f
        const val MIN_ZOOM = 0.4f
        const val MAX_ZOOM = 6f
    }
}
