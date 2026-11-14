package it.tratto.notes.feature.editor.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.withMatrix
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.feature.editor.document.Camera
import it.tratto.notes.feature.editor.document.DocumentLayout
import it.tratto.notes.feature.editor.document.EditorDocument
import androidx.ink.strokes.Stroke as InkStroke

/** Colors used by the canvas, from the design tokens of the current theme. */
data class CanvasColors(
    val paper: Int,
    val desk: Int,
    val hairline: Int,
    val darkInk: Int,
    val darkPaper: Boolean,
)

/**
 * Draws the pages and the finished strokes of the visible part of the document. Ink strokes are built once per
 * stroke id and cached; only pages intersecting the viewport are drawn. Highlighters are drawn under the ink.
 */
internal class DocumentView(context: Context) : View(context) {
    private val renderer = CanvasStrokeRenderer.create()
    private val inkCache = HashMap<StrokeId, InkStroke>()
    private val worldToScreen = Matrix()
    private val strokeToScreen = Matrix()
    private val paperPaint = Paint()
    private val borderPaint = Paint().apply { style = Paint.Style.STROKE }
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    private var document: EditorDocument? = null
    private var layout = DocumentLayout(emptyList())
    private var colors: CanvasColors? = null

    var camera: Camera = Camera()
        set(value) {
            field = value
            invalidate()
        }

    fun setDocument(newDocument: EditorDocument, newColors: CanvasColors) {
        if (newColors != colors) {
            inkCache.clear() // display colors depend on the theme
            colors = newColors
            paperPaint.color = newColors.paper
            borderPaint.color = newColors.hairline
            patternPaint.color = newColors.hairline
        }
        if (newDocument !== document) {
            document = newDocument
            layout = DocumentLayout(newDocument.pages)
            val alive = newDocument.strokes.values.flatMapTo(HashSet()) { strokes -> strokes.map { it.id } }
            inkCache.keys.retainAll(alive)
        }
        invalidate()
    }

    /** Pre-builds a just-finished stroke so it is drawn in the same frame the wet stroke is removed. */
    fun prepare(stroke: Stroke) {
        colors?.let { inkCache[stroke.id] = InkAdapter.toInkStroke(stroke, displayColor(stroke, it)) }
    }

    fun documentLayout(): DocumentLayout = layout

    fun scale(): Float = camera.scale(width, layout.width)

    fun worldToScreenMatrix(out: Matrix): Matrix {
        val s = scale()
        out.setTranslate(-camera.left, -camera.top)
        out.postScale(s, s)
        return out
    }

    override fun onDraw(canvas: Canvas) {
        val doc = document ?: return
        val colors = colors ?: return
        canvas.drawColor(colors.desk)
        if (doc.pages.isEmpty()) return
        val s = scale()
        worldToScreenMatrix(worldToScreen)
        borderPaint.strokeWidth = 1f
        val visible = layout.visiblePages(camera.top, camera.top + height / s)
        for (index in visible) {
            val page = doc.pages[index]
            val top = layout.pageTop(index)
            canvas.withMatrix(worldToScreen) {
                drawRect(0f, top, page.width, top + page.height, paperPaint)
                PagePattern.draw(this, page, top, pixelWorld = 1f / s, paint = patternPaint)
            }
            drawPageBorder(canvas, top, page.width, page.height, s)
            strokeToScreen.set(worldToScreen)
            strokeToScreen.preTranslate(0f, top)
            val strokes = doc.strokesOf(page.id)
            strokes.forEach { if (it.tool.drawnUnderInk) draw(canvas, it, colors) }
            strokes.forEach { if (!it.tool.drawnUnderInk) draw(canvas, it, colors) }
        }
    }

    /** 1 px hairline around the page, in screen space so it stays thin at any zoom. */
    private fun drawPageBorder(canvas: Canvas, top: Float, w: Float, h: Float, s: Float) {
        val left = -camera.left * s
        val y = (top - camera.top) * s
        canvas.drawRect(left, y, left + w * s, y + h * s, borderPaint)
    }

    private fun draw(canvas: Canvas, stroke: Stroke, colors: CanvasColors) {
        val ink = inkCache.getOrPut(stroke.id) { InkAdapter.toInkStroke(stroke, displayColor(stroke, colors)) }
        // CanvasStrokeRenderer expects the canvas already transformed by the same matrix it receives.
        canvas.withMatrix(strokeToScreen) { renderer.draw(this, ink, strokeToScreen) }
    }

    private fun displayColor(stroke: Stroke, colors: CanvasColors) =
        InkAdapter.displayColor(stroke.colorArgb, colors.darkPaper, colors.darkInk)
}
