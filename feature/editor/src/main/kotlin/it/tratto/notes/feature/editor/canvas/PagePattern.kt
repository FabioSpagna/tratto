package it.tratto.notes.feature.editor.canvas

import android.graphics.Canvas
import android.graphics.Paint
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground

/**
 * Paper patterns in world coordinates (docs/DESIGN.md → Sfondi pagina): light hairlines that never compete with the
 * ink. Lined: 8 mm with a 25 mm top margin; grid and dots: 5 mm.
 */
internal object PagePattern {
    private const val LINE_SPACING_MM = 8f
    private const val TOP_MARGIN_MM = 25f
    private const val GRID_MM = 5f

    private val dotCache = HashMap<Pair<Float, Float>, FloatArray>()

    /** [pixelWorld] is the size of one screen pixel in world units, so lines stay 1 px thin at any zoom. */
    fun draw(canvas: Canvas, page: Page, top: Float, pixelWorld: Float, paint: Paint) {
        paint.strokeWidth = pixelWorld
        when (page.background) {
            PageBackground.BLANK -> Unit
            PageBackground.LINED -> {
                var y = top + TOP_MARGIN_MM * Page.UNITS_PER_MM
                while (y < top + page.height) {
                    canvas.drawLine(0f, y, page.width, y, paint)
                    y += LINE_SPACING_MM * Page.UNITS_PER_MM
                }
            }
            PageBackground.GRID -> {
                val step = GRID_MM * Page.UNITS_PER_MM
                var x = step
                while (x < page.width) { canvas.drawLine(x, top, x, top + page.height, paint); x += step }
                var y = top + step
                while (y < top + page.height) { canvas.drawLine(0f, y, page.width, y, paint); y += step }
            }
            PageBackground.DOTTED -> {
                paint.strokeWidth = pixelWorld * 2.5f
                canvas.save()
                canvas.translate(0f, top)
                canvas.drawPoints(dots(page.width, page.height), paint)
                canvas.restore()
            }
        }
    }

    private fun dots(width: Float, height: Float): FloatArray = dotCache.getOrPut(width to height) {
        val step = GRID_MM * Page.UNITS_PER_MM
        val points = ArrayList<Float>()
        var y = step
        while (y < height) {
            var x = step
            while (x < width) {
                points += x
                points += y
                x += step
            }
            y += step
        }
        points.toFloatArray()
    }
}
