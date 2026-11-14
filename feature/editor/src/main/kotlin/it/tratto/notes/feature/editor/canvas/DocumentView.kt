package it.tratto.notes.feature.editor.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withMatrix
import androidx.core.graphics.withTranslation
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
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
    val accent: Int,
)

/** The selected area of a page (page coordinates), outlined while a lasso selection is active. */
data class SelectionBox(val pageId: PageId, val bounds: Bounds)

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

    // Simple sans font (Inter, bundled) for typed text, regardless of the vendor's system font.
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, it.tratto.notes.core.designsystem.R.font.inter_variable)
    }
    private val textLayouts = HashMap<TextBoxId, Pair<TextBox, StaticLayout>>()
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lassoPath = Path()

    private var document: EditorDocument? = null
    private var layout = DocumentLayout(emptyList())
    private var colors: CanvasColors? = null

    var selection: SelectionBox? = null
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    /** A search hit to highlight until the next tap. */
    var highlight: SelectionBox? = null
        set(value) {
            field = value
            invalidate()
        }
    private val highlightPaint = Paint()

    /** Lasso being drawn, world coordinates x0, y0, x1, y1, ... */
    var lasso: List<Float>? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Text box being edited in place (drawn by the editor overlay instead). */
    var editingTextBox: TextBoxId? = null
        set(value) {
            field = value
            invalidate()
        }

    /** The text box under a page point, if any. */
    fun textBoxAt(pageIndex: Int, x: Float, y: Float): TextBoxId? {
        val page = document?.pages?.getOrNull(pageIndex) ?: return null
        return document?.textBoxesOf(page.id)?.lastOrNull { box ->
            val height = layoutOf(box).height
            x >= box.x && x <= box.x + box.width && y >= box.y && y <= box.y + height
        }?.id
    }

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
            textPaint.color = newColors.darkInk
            textLayouts.clear()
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
            canvas.withMatrix(strokeToScreen) {
                doc.textBoxesOf(page.id).forEach { box -> if (box.id != editingTextBox) drawTextBox(this, box) }
                selection?.takeIf { it.pageId == page.id }?.let { drawSelection(this, it, s, colors) }
                highlight?.takeIf { it.pageId == page.id }?.let { h ->
                    highlightPaint.color = (colors.accent and 0x00FFFFFF) or 0x33000000
                    val pad = 6f / s
                    drawRect(h.bounds.minX - pad, h.bounds.minY - pad, h.bounds.maxX + pad, h.bounds.maxY + pad, highlightPaint)
                }
            }
        }
        lasso?.let { drawLasso(canvas, it, s, colors) }
    }

    private fun drawTextBox(canvas: Canvas, box: TextBox) {
        canvas.withTranslation(box.x, box.y) { layoutOf(box).draw(this) }
    }

    private fun drawSelection(canvas: Canvas, box: SelectionBox, s: Float, colors: CanvasColors) {
        val pad = 8f / s
        outlinePaint.color = colors.accent
        outlinePaint.strokeWidth = 1.5f / s
        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f / s, 8f / s), 0f)
        canvas.drawRect(box.bounds.minX - pad, box.bounds.minY - pad, box.bounds.maxX + pad, box.bounds.maxY + pad, outlinePaint)
    }

    private fun drawLasso(canvas: Canvas, points: List<Float>, s: Float, colors: CanvasColors) {
        if (points.size < 4) return
        lassoPath.reset()
        lassoPath.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lassoPath.lineTo(points[i], points[i + 1])
        outlinePaint.color = colors.accent
        outlinePaint.strokeWidth = 1.5f / s
        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f / s, 8f / s), 0f)
        canvas.withMatrix(worldToScreen) { drawPath(lassoPath, outlinePaint) }
    }

    /** Wrapped text layout of a box in page units, cached until the box or the theme changes. */
    private fun layoutOf(box: TextBox): StaticLayout {
        textLayouts[box.id]?.takeIf { it.first == box }?.let { return it.second }
        textPaint.textSize = box.fontSize
        val layout = StaticLayout.Builder.obtain(box.text, 0, box.text.length, TextPaint(textPaint), box.width.toInt().coerceAtLeast(1))
            .setLineSpacing(0f, 1.15f)
            .build()
        textLayouts[box.id] = box to layout
        return layout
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
