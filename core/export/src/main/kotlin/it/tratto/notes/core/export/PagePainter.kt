package it.tratto.notes.core.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.Ruling
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.ToolType
import javax.inject.Inject

/** Draws a page on light paper (PDF export and library thumbnails): highlighters under the ink, then typed text. */
internal class PagePainter @Inject constructor(private val typesetter: TextBoxTypesetter) {

    /** [scale] = canvas units per page unit; [withPattern] draws the lined paper (thumbnails). */
    fun draw(canvas: Canvas, page: Page, strokes: List<Stroke>, textBoxes: List<TextBox>, scale: Float, withPattern: Boolean = false) {
        canvas.drawColor(Color.WHITE)
        canvas.withScale(scale, scale) {
            if (withPattern && page.background == PageBackground.LINED) drawRuling(this, page)
            strokes.filter { it.tool.drawnUnderInk }.forEach { drawStroke(this, it) }
            strokes.filterNot { it.tool.drawnUnderInk }.forEach { drawStroke(this, it) }
            textBoxes.forEach { box -> withTranslation(box.x, box.y) { typesetter.layout(box, INK).draw(this) } }
        }
    }

    private fun drawRuling(canvas: Canvas, page: Page) {
        val paint = Paint().apply { color = RULING; strokeWidth = 1.5f }
        var y = Ruling.TOP
        while (y < page.height) {
            canvas.drawLine(0f, y, page.width, y, paint)
            y += Ruling.SPACING
        }
    }

    /** Strokes as vector polylines; pressure pens use the average pressure for the width. */
    private fun drawStroke(canvas: Canvas, stroke: Stroke) {
        val p = stroke.points
        val pressure = p.pressures?.average()?.toFloat() ?: 1f
        val width = if (stroke.tool == ToolType.BALLPOINT) stroke.size * (0.4f + 0.8f * pressure) else stroke.size
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.colorArgb
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = if (stroke.tool == ToolType.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (p.size == 1) {
            canvas.drawPoint(p.xs[0], p.ys[0], paint)
            return
        }
        val path = Path().apply {
            moveTo(p.xs[0], p.ys[0])
            for (i in 1 until p.size) lineTo(p.xs[i], p.ys[i])
        }
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val INK = 0xFF1A1A1A.toInt()
        const val RULING = 0xFFD9D5CC.toInt()
    }
}
