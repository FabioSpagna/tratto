package it.tratto.notes.feature.editor.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.export.TextBoxTypesetter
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
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Words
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
    /** Words about to be erased are tinted with it. */
    val danger: Int,
)

/** A word of a text box under a gesture: its box, the word, which occurrence in the box, its area (page units). */
data class WordHit(val boxId: TextBoxId, val word: String, val occurrence: Int, val bounds: Bounds, val doubtful: Boolean)

/** Live reading of the line being written, drawn faintly just above its handwriting (page coordinates). */
data class LivePreviewText(val pageId: PageId, val bounds: Bounds, val text: String)

/** Areas of a page (page coordinates) that the gesture being drawn will erase. */
data class ErasePreview(val pageId: PageId, val areas: List<Bounds>)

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
    private val typesetter = TextBoxTypesetter(ResourcesCompat.getFont(context, it.tratto.notes.core.designsystem.R.font.inter_variable))
    private var textColor = 0
    private val textLayouts = HashMap<TextBoxId, Pair<TextBox, StaticLayout>>()
    private val textWords = HashMap<TextBoxId, Pair<TextBox, List<WordHit>>>()
    private val textPieces = HashMap<TextBoxId, Pair<TextBox, List<PlacedWord>>>()
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val previewPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, it.tratto.notes.core.designsystem.R.font.inter_variable)
        textSize = TextBox.DEFAULT_FONT_SIZE * PREVIEW_TEXT_SCALE
    }
    private val doubtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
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

    /** Words the gesture being drawn will erase (page coordinates), tinted until the pen lifts. */
    var erasePreview: ErasePreview? = null
        set(value) {
            if (field != value) invalidate()
            field = value
        }
    private val erasePaint = Paint()

    /** The loop being drawn erases (area eraser) instead of selecting: drawn in the danger color. */
    var lassoErasing = false

    /** Lasso being drawn, world coordinates x0, y0, x1, y1, ... */
    var lasso: List<Float>? = null
        set(value) {
            field = value
            invalidate()
        }

    var livePreview: LivePreviewText? = null
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    /** The one page shown (pages are turned one at a time), or -1 for every page in view. */
    var onlyPage: Int = -1
        set(value) {
            if (field != value) invalidate()
            field = value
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

    /**
     * The word at a page point: an underlined one with a finger-sized margin first (they are meant to be tapped),
     * otherwise any word right under the point. [exact]: only the word under the point (pen taps).
     */
    fun wordAt(pageIndex: Int, x: Float, y: Float, exact: Boolean = false): WordHit? {
        val boxes = boxesOn(pageIndex).asReversed()
        if (exact) return boxes.firstNotNullOfOrNull { box -> hits(box).firstOrNull { it.bounds.contains(x, y, 0f) } }
        val margin = DOUBT_TOUCH_SLOP / scale()
        return boxes.firstNotNullOfOrNull { box -> hits(box).firstOrNull { it.doubtful && it.bounds.contains(x, y, margin) } }
            ?: boxes.firstNotNullOfOrNull { box -> hits(box).firstOrNull { it.bounds.contains(x, y, WORD_TOUCH_SLOP / scale()) } }
    }

    /**
     * The written pieces (words, numbers, signs) an eraser circle of [radius] at a page point touches, one per box
     * (the gesture moves on): box id and the piece's characters in the text as shown.
     */
    fun wordsTouching(pageIndex: Int, x: Float, y: Float, radius: Float): List<Pair<TextBoxId, IntRange>> =
        boxesOn(pageIndex).mapNotNull { box ->
            typesetter.wordsIn(layoutOf(box), box, Words.PIECE).firstOrNull { it.bounds.contains(x, y, radius) }?.let { box.id to it.shown }
        }

    /** The word circled by [polygon] (page coordinates): the first whose centre is inside it. */
    fun wordInside(pageIndex: Int, polygon: FloatArray): WordHit? = boxesOn(pageIndex).firstNotNullOfOrNull { box ->
        hits(box).firstOrNull { SelectionGeometry.contains(polygon, (it.bounds.minX + it.bounds.maxX) / 2, (it.bounds.minY + it.bounds.maxY) / 2) }
    }

    /** Every written piece (words, numbers, signs) of each text box on the page, as the eraser and scribbles see them. */
    fun piecesOn(pageIndex: Int): Map<TextBoxId, List<PlacedWord>> = boxesOn(pageIndex).associate { box ->
        box.id to (textPieces[box.id]?.takeIf { it.first == box }?.second
            ?: typesetter.wordsIn(layoutOf(box), box, Words.PIECE).also { textPieces[box.id] = box to it })
    }

    private fun boxesOn(pageIndex: Int): List<TextBox> {
        val page = document?.pages?.getOrNull(pageIndex) ?: return emptyList()
        return document?.textBoxesOf(page.id).orEmpty().filter { it.id != editingTextBox }
    }

    private fun hits(box: TextBox): List<WordHit> {
        textWords[box.id]?.takeIf { it.first == box }?.let { return it.second }
        val words = typesetter.wordsIn(layoutOf(box), box).map { WordHit(box.id, it.word, it.occurrence, it.bounds, it.word in box.doubts) }
        textWords[box.id] = box to words
        return words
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
            textColor = newColors.darkInk
            textLayouts.clear()
            textWords.clear()
            textPieces.clear()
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
            if (onlyPage >= 0 && index != onlyPage) continue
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
                doc.textBoxesOf(page.id).forEach { box -> if (box.id != editingTextBox) drawTextBox(this, box, s) }
                selection?.takeIf { it.pageId == page.id }?.let { drawSelection(this, it, s, colors) }
                erasePreview?.takeIf { it.pageId == page.id }?.let { drawErasePreview(this, it, s, colors) }
                livePreview?.takeIf { it.pageId == page.id }?.let { drawPreview(this, it) }
                highlight?.takeIf { it.pageId == page.id }?.let { h ->
                    highlightPaint.color = (colors.accent and 0x00FFFFFF) or 0x33000000
                    val pad = 6f / s
                    drawRect(h.bounds.minX - pad, h.bounds.minY - pad, h.bounds.maxX + pad, h.bounds.maxY + pad, highlightPaint)
                }
            }
        }
        lasso?.let { drawLasso(canvas, it, s, colors) }
    }

    private fun drawTextBox(canvas: Canvas, box: TextBox, s: Float) {
        canvas.withTranslation(box.x, box.y) { layoutOf(box).draw(this) }
        if (box.doubts.isEmpty()) return
        // Thin dotted line under each doubtful word, constant on screen at any zoom.
        doubtPaint.color = (textColor and 0x00FFFFFF) or 0x99000000.toInt()
        doubtPaint.strokeWidth = 1.5f / s
        doubtPaint.pathEffect = DashPathEffect(floatArrayOf(0.1f / s, 4f / s), 0f)
        hits(box).forEach { hit ->
            if (!hit.doubtful) return@forEach
            val y = hit.bounds.maxY + 2f / s
            canvas.drawLine(hit.bounds.minX, y, hit.bounds.maxX, y, doubtPaint)
        }
    }

    private fun Bounds.contains(x: Float, y: Float, margin: Float) =
        x >= minX - margin && x <= maxX + margin && y >= minY - margin && y <= maxY + margin

    /** Muted, smaller than body text, on the left edge of the handwriting and just above it. */
    private fun drawPreview(canvas: Canvas, preview: LivePreviewText) {
        previewPaint.color = (textColor and 0x00FFFFFF) or 0x80000000.toInt()
        canvas.drawText(preview.text, preview.bounds.minX, preview.bounds.minY - PREVIEW_GAP, previewPaint)
    }

    private fun drawSelection(canvas: Canvas, box: SelectionBox, s: Float, colors: CanvasColors) {
        val pad = 8f / s
        outlinePaint.color = colors.accent
        outlinePaint.strokeWidth = 1.5f / s
        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f / s, 8f / s), 0f)
        canvas.drawRect(box.bounds.minX - pad, box.bounds.minY - pad, box.bounds.maxX + pad, box.bounds.maxY + pad, outlinePaint)
    }

    private fun drawErasePreview(canvas: Canvas, preview: ErasePreview, s: Float, colors: CanvasColors) {
        erasePaint.color = (colors.danger and 0x00FFFFFF) or 0x30000000
        val pad = 3f / s
        preview.areas.forEach { b -> canvas.drawRect(b.minX - pad, b.minY - pad, b.maxX + pad, b.maxY + pad, erasePaint) }
    }

    private fun drawLasso(canvas: Canvas, points: List<Float>, s: Float, colors: CanvasColors) {
        if (points.size < 4) return
        lassoPath.reset()
        lassoPath.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lassoPath.lineTo(points[i], points[i + 1])
        outlinePaint.color = if (lassoErasing) colors.danger else colors.accent
        outlinePaint.strokeWidth = 1.5f / s
        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(10f / s, 8f / s), 0f)
        canvas.withMatrix(worldToScreen) { drawPath(lassoPath, outlinePaint) }
    }

    /** Wrapped text layout of a box in page units, cached until the box or the theme changes. */
    private fun layoutOf(box: TextBox): StaticLayout {
        textLayouts[box.id]?.takeIf { it.first == box }?.let { return it.second }
        val layout = typesetter.layout(box, textColor)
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

    private companion object {
        /** Extra touch area around an underlined word, in screen px. */
        const val DOUBT_TOUCH_SLOP = 16f
        const val WORD_TOUCH_SLOP = 4f
        const val PREVIEW_TEXT_SCALE = 0.75f
        /** Page units between the preview's baseline and the top of the handwriting. */
        const val PREVIEW_GAP = 8f
    }
}
