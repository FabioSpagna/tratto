package it.tratto.notes.feature.editor.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.StrokeInput
import androidx.input.motionprediction.MotionEventPredictor
import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.document.Camera
import it.tratto.notes.feature.editor.document.EditorDocument
import kotlin.math.hypot
import androidx.ink.strokes.Stroke as InkStroke

/** Events from the canvas to the state holder. Coordinates are page coordinates. */
interface CanvasListener {
    fun onStrokeFinished(stroke: Stroke)
    fun onEraseStart(pageId: PageId)
    fun onErase(circle: EraserCircle)
    fun onEraseEnd()
    fun onCameraChanged(camera: Camera)
    fun onVisiblePageChanged(index: Int, count: Int)

    /** The stylus "switch tool" gesture (e.g. double tap on the pen barrel). */
    fun onPenToolSwitch()

    /** A closed lasso drawn on [pageId]; [polygon] is x0, y0, x1, y1, ... in page coordinates. */
    fun onLasso(pageId: PageId, polygon: FloatArray)

    /** A finger tap on a text box. */
    fun onTextBoxTapped(id: TextBoxId, screen: TextBoxScreen)

    /** A tap on an underlined (doubtful) word; [screenX], [screenY] = just below the word, in view px. */
    fun onDoubtTapped(id: TextBoxId, word: String, occurrence: Int, screenX: Float, screenY: Float)

    /** The eraser touched a text box. */
    fun onEraseTextBox(id: TextBoxId)

    /** A finger held still on the paper (selects the handwriting there). Page coordinates. */
    fun onLongPress(pageId: PageId, x: Float, y: Float)

    /** A finger tap on empty paper (clears the selection). */
    fun onEmptyTap()
}

enum class PenMode { DRAW, ERASE, LASSO }

/** Where a text box is on screen (px) and the current zoom, so it can be edited in place. */
data class TextBoxScreen(val left: Float, val top: Float, val width: Float, val scale: Float)

/** What the stylus does right now. */
data class PenSettings(val type: ToolType, val colorArgb: Int, val size: Float, val mode: PenMode)

/**
 * Writing surface. Only stylus pointers write or erase (palm rejection: fingers and palms never leave marks);
 * fingers pan, scroll and pinch-zoom. The wet stroke is drawn by [InProgressStrokesView] on the front buffer for
 * low latency; finished strokes are handed to [DocumentView].
 */
// InlinedApi: FLAG_CANCELED (API 33) and KEYCODE_STYLUS_BUTTON_TAIL (API 34) are plain int constants;
// on older Android versions the system simply never sends them, so reading them is safe.
@SuppressLint("ViewConstructor", "InlinedApi")
class InkCanvasView(context: Context, private val listener: CanvasListener) :
    FrameLayout(context), InProgressStrokesFinishedListener {

    private val documentView = DocumentView(context)
    private val inProgress = InProgressStrokesView(context)
    private val predictor = MotionEventPredictor.newInstance(this)
    private val screenToWorld = Matrix()
    private val worldToScreen = Matrix()
    private val eraserRadiusPx = ERASER_RADIUS_DP * resources.displayMetrics.density

    private var document: EditorDocument? = null
    private var pen = PenSettings(ToolType.BALLPOINT, 0, 3f, PenMode.DRAW)
    private var colors: CanvasColors? = null
    private var lastVisiblePage = -1

    // Stylus gesture state
    private var stylusPointerId = NO_POINTER
    private var strokeId: InProgressStrokeId? = null
    private var erasePage = -1
    private var lastEraseX = 0f
    private var lastEraseY = 0f
    private var lassoPage = -1
    private val lassoPoints = ArrayList<Float>()

    // Pen tap on typed text: opens it for editing instead of leaving a dot
    private var penDownX = 0f
    private var penDownY = 0f
    private var penDownTime = 0L
    private var penOverText = false

    // Finger tap detection (a tap opens text boxes or clears the selection)
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapDownTime = 0L
    private var tapCandidate = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = Runnable { onLongPressed() }

    // Finger navigation state
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastSpan = 0f
    private var lastFingerCount = 0

    init {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        addView(documentView, LayoutParams(match, match))
        addView(inProgress, LayoutParams(match, match))
        inProgress.addFinishedStrokesListener(this)
        // Focusable so that stylus key events (pen double tap) reach the canvas.
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
        // Warm up native code, front buffer and brushes now: otherwise the first stroke starts late.
        inProgress.eagerInit()
        InkAdapter.warmUp()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        keyCode in PEN_TOOL_SWITCH_KEYS || super.onKeyDown(keyCode, event)

    /** Handled on key up, once per gesture; consuming it keeps the vendor default action from also running. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode !in PEN_TOOL_SWITCH_KEYS) return super.onKeyUp(keyCode, event)
        listener.onPenToolSwitch()
        return true
    }

    var camera: Camera
        get() = documentView.camera
        set(value) = applyCamera(value)

    fun render(
        newDocument: EditorDocument,
        newPen: PenSettings,
        newColors: CanvasColors,
        selection: SelectionBox?,
        editing: TextBoxId?,
        preview: LivePreviewText? = null,
    ) {
        documentView.editingTextBox = editing
        documentView.livePreview = preview
        pen = newPen
        colors = newColors
        documentView.selection = selection
        if (newDocument !== document) {
            document = newDocument
            documentView.setDocument(newDocument, newColors)
            applyCamera(documentView.camera) // the document may have grown: re-clamp
        } else {
            documentView.setDocument(newDocument, newColors)
        }
    }

    /** Scrolls to [pageIndex] and highlights [bounds] (minX, minY, maxX, maxY in page coordinates), e.g. a search hit. */
    fun focusOn(pageIndex: Int, bounds: List<Float>) {
        val doc = document ?: return
        val page = doc.pages.getOrNull(pageIndex) ?: return
        val layout = documentView.documentLayout()
        documentView.highlight = SelectionBox(page.id, Bounds(bounds[0], bounds[1], bounds[2], bounds[3]))
        val visibleHeight = if (height > 0) height / documentView.scale() else 0f
        applyCamera(documentView.camera.copy(top = layout.pageTop(pageIndex) + bounds[1] - visibleHeight / 3))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cancelStylusGesture() // window resize / rotation / multi-window: never keep a half stroke
        applyCamera(documentView.camera)
    }

    /** All touches are handled here, never by the child views. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility") // writing surface; accessibility actions live in the toolbar
    override fun onTouchEvent(event: MotionEvent): Boolean {
        predictor.record(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onPointerUp(event)
            MotionEvent.ACTION_CANCEL -> {
                cancelStylusGesture()
                lastFingerCount = 0
            }
        }
        return true
    }

    private fun onPointerDown(event: MotionEvent) {
        val index = event.actionIndex
        if (event.isStylus(index) && stylusPointerId == NO_POINTER) {
            lastFingerCount = 0 // the pen takes over any finger navigation
            tapCandidate = false
            removeCallbacks(longPress)
            stylusPointerId = event.getPointerId(index)
            requestUnbufferedDispatch(event)
            when {
                pen.mode == PenMode.ERASE || event.isEraserInput(index) -> startErase(event, index)
                pen.mode == PenMode.LASSO -> startLasso(event, index)
                else -> {
                    penDownX = event.getX(index)
                    penDownY = event.getY(index)
                    penDownTime = event.eventTime
                    penOverText = isOverText(penDownX, penDownY)
                    startStroke(event)
                }
            }
        } else if (stylusPointerId == NO_POINTER) {
            tapCandidate = event.actionMasked == MotionEvent.ACTION_DOWN
            tapDownX = event.getX(index)
            tapDownY = event.getY(index)
            tapDownTime = event.eventTime
            removeCallbacks(longPress)
            if (tapCandidate) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            resetFingerTracking(event)
        }
    }

    private fun onMove(event: MotionEvent) {
        if (stylusPointerId != NO_POINTER) {
            val index = event.findPointerIndex(stylusPointerId)
            if (index < 0) return
            val id = strokeId
            if (id != null) {
                inProgress.addToStroke(event, stylusPointerId, id, predictor.predict())
                if (hypot(event.getX(index) - penDownX, event.getY(index) - penDownY) > touchSlop) penOverText = false
            } else if (erasePage >= 0) {
                eraseTo(event.getX(index), event.getY(index))
            } else if (lassoPage >= 0) {
                addLassoPoint(event.getX(index), event.getY(index))
            }
        } else {
            if (tapCandidate && (event.pointerCount > 1 || hypot(event.x - tapDownX, event.y - tapDownY) > touchSlop)) {
                tapCandidate = false
                removeCallbacks(longPress)
            }
            navigate(event)
        }
    }

    private fun onPointerUp(event: MotionEvent) {
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)
        if (pointerId == stylusPointerId) {
            val canceled = event.flags and MotionEvent.FLAG_CANCELED != 0 // palm detected by the system
            val id = strokeId
            when {
                id != null && canceled -> inProgress.cancelStroke(id, event)
                id != null && isPenTapOnText(event) -> {
                    inProgress.cancelStroke(id, event)
                    onTap(event.getX(index), event.getY(index))
                }
                id != null -> inProgress.finishStroke(event, pointerId, id)
                erasePage >= 0 -> listener.onEraseEnd()
                lassoPage >= 0 && !canceled -> finishLasso()
            }
            strokeId = null
            erasePage = -1
            clearLasso()
            stylusPointerId = NO_POINTER
        } else if (stylusPointerId == NO_POINTER) {
            val isTap = tapCandidate && event.actionMasked == MotionEvent.ACTION_UP &&
                event.eventTime - tapDownTime < TAP_TIMEOUT_MS
            tapCandidate = false
            removeCallbacks(longPress)
            if (isTap) onTap(event.x, event.y)
            resetFingerTracking(event, excludeIndex = index)
        }
    }

    private fun isOverText(x: Float, y: Float): Boolean {
        val world = toWorld(x, y)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        return pageIndex >= 0 && documentView.textBoxAt(pageIndex, world[0], world[1] - layout.pageTop(pageIndex)) != null
    }

    private fun isPenTapOnText(event: MotionEvent): Boolean =
        penOverText && event.eventTime - penDownTime < TAP_TIMEOUT_MS

    private fun startStroke(event: MotionEvent) {
        val brush = InkAdapter.brush(pen.type, displayColor(pen.colorArgb), pen.size)
        documentView.worldToScreenMatrix(worldToScreen).invert(screenToWorld)
        strokeId = inProgress.startStroke(event, stylusPointerId, brush, screenToWorld)
    }

    private fun startErase(event: MotionEvent, index: Int) {
        val world = toWorld(event.getX(index), event.getY(index))
        erasePage = documentView.documentLayout().pageIndexAt(world[1])
        val doc = document ?: return
        if (erasePage < 0) return
        listener.onEraseStart(doc.pages[erasePage].id)
        lastEraseX = event.getX(index)
        lastEraseY = event.getY(index)
        eraseAtScreen(lastEraseX, lastEraseY)
    }

    private fun startLasso(event: MotionEvent, index: Int) {
        val world = toWorld(event.getX(index), event.getY(index))
        lassoPage = documentView.documentLayout().pageIndexAt(world[1])
        lassoPoints.clear()
        addLassoPoint(event.getX(index), event.getY(index))
    }

    private fun addLassoPoint(x: Float, y: Float) {
        val world = toWorld(x, y)
        lassoPoints += world[0]
        lassoPoints += world[1]
        documentView.lasso = lassoPoints
    }

    private fun finishLasso() {
        val doc = document ?: return
        val page = doc.pages.getOrNull(lassoPage) ?: return
        val top = documentView.documentLayout().pageTop(lassoPage)
        val polygon = FloatArray(lassoPoints.size) { i -> if (i % 2 == 0) lassoPoints[i] else lassoPoints[i] - top }
        listener.onLasso(page.id, polygon)
    }

    private fun clearLasso() {
        lassoPage = -1
        lassoPoints.clear()
        documentView.lasso = null
    }

    private fun onLongPressed() {
        if (!tapCandidate || stylusPointerId != NO_POINTER) return
        tapCandidate = false
        val doc = document ?: return
        val world = toWorld(tapDownX, tapDownY)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        val page = doc.pages.getOrNull(pageIndex) ?: return
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        listener.onLongPress(page.id, world[0], world[1] - layout.pageTop(pageIndex))
    }

    private fun onTap(x: Float, y: Float) {
        val doc = document ?: return
        val world = toWorld(x, y)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        val box = if (pageIndex >= 0) documentView.textBoxAt(pageIndex, world[0], world[1] - layout.pageTop(pageIndex)) else null
        documentView.highlight = null
        val s = documentView.scale()
        val pageTop = layout.pageTop(pageIndex.coerceAtLeast(0))
        val doubt = if (pageIndex >= 0) documentView.doubtAt(pageIndex, world[0], world[1] - pageTop) else null
        if (doubt != null) {
            val camera = documentView.camera
            listener.onDoubtTapped(
                doubt.boxId, doubt.word, doubt.occurrence,
                screenX = (doubt.bounds.minX - camera.left) * s,
                screenY = (pageTop + doubt.bounds.maxY - camera.top) * s,
            )
            return
        }
        if (box == null) {
            listener.onEmptyTap()
            return
        }
        val tb = doc.textBoxesOf(doc.pages[pageIndex].id).first { it.id == box }
        val screen = TextBoxScreen(
            left = (tb.x - documentView.camera.left) * s,
            top = (pageTop + tb.y - documentView.camera.top) * s,
            width = tb.width * s,
            scale = s,
        )
        listener.onTextBoxTapped(box, screen)
    }

    /** Erases along the segment from the last eraser position, so fast movements leave no gaps. */
    private fun eraseTo(x: Float, y: Float) {
        val distance = hypot(x - lastEraseX, y - lastEraseY)
        val steps = (distance / (eraserRadiusPx / 2)).toInt().coerceAtLeast(1)
        for (step in 1..steps) {
            val t = step.toFloat() / steps
            eraseAtScreen(lastEraseX + (x - lastEraseX) * t, lastEraseY + (y - lastEraseY) * t)
        }
        lastEraseX = x
        lastEraseY = y
    }

    private fun eraseAtScreen(x: Float, y: Float) {
        val world = toWorld(x, y)
        val pageTop = documentView.documentLayout().pageTop(erasePage)
        listener.onErase(EraserCircle(world[0], world[1] - pageTop, eraserRadiusPx / documentView.scale()))
        documentView.textBoxAt(erasePage, world[0], world[1] - pageTop)?.let(listener::onEraseTextBox)
    }

    /** One- or two-finger navigation: pan with the focus point, pinch to zoom around it. */
    private fun navigate(event: MotionEvent) {
        val fingers = event.pointerCount
        if (fingers != lastFingerCount) {
            resetFingerTracking(event)
            return
        }
        val (focusX, focusY, span) = focusAndSpan(event)
        var next = documentView.camera
        val layout = documentView.documentLayout()
        if (fingers >= 2 && lastSpan > 0f && span > 0f) {
            next = next.zoomBy(span / lastSpan, focusX, focusY, width, layout.width)
        }
        next = next.panBy(focusX - lastFocusX, focusY - lastFocusY, next.scale(width, layout.width))
        applyCamera(next)
        lastFocusX = focusX
        lastFocusY = focusY
        lastSpan = span
    }

    private fun resetFingerTracking(event: MotionEvent, excludeIndex: Int = -1) {
        val (focusX, focusY, span) = focusAndSpan(event, excludeIndex)
        lastFocusX = focusX
        lastFocusY = focusY
        lastSpan = span
        lastFingerCount = if (excludeIndex >= 0) event.pointerCount - 1 else event.pointerCount
    }

    private fun focusAndSpan(event: MotionEvent, excludeIndex: Int = -1): Triple<Float, Float, Float> {
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            sumX += event.getX(i)
            sumY += event.getY(i)
            count++
        }
        if (count == 0) return Triple(0f, 0f, 0f)
        val fx = sumX / count
        val fy = sumY / count
        var spanSum = 0f
        for (i in 0 until event.pointerCount) {
            if (i != excludeIndex) spanSum += hypot(event.getX(i) - fx, event.getY(i) - fy)
        }
        return Triple(fx, fy, if (count >= 2) spanSum / count else 0f)
    }

    private fun applyCamera(camera: Camera) {
        val layout = documentView.documentLayout()
        if (width == 0 || layout.width == 0f) {
            documentView.camera = camera
            return
        }
        val clamped = camera.clamped(width, height, layout.width, layout.height)
        documentView.camera = clamped
        listener.onCameraChanged(clamped)
        reportVisiblePage()
    }

    private fun reportVisiblePage() {
        val doc = document ?: return
        val centerWorldY = documentView.camera.top + height / 2f / documentView.scale()
        val index = documentView.documentLayout().pageIndexAt(centerWorldY)
        if (index != lastVisiblePage) {
            lastVisiblePage = index
            listener.onVisiblePageChanged(index, doc.pages.size)
        }
    }

    /** Hands finished wet strokes to the document: prepared in the same frame to avoid any flicker. */
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, InkStroke>) {
        val doc = document
        if (doc != null) {
            strokes.values.forEach { ink -> toDomain(ink, doc)?.let { stroke ->
                documentView.prepare(stroke)
                listener.onStrokeFinished(stroke)
            } }
        }
        documentView.invalidate()
        inProgress.removeFinishedStrokes(strokes.keys)
    }

    private fun toDomain(ink: InkStroke, doc: EditorDocument): Stroke? {
        if (ink.inputs.size == 0) return null
        val layout = documentView.documentLayout()
        val firstY = ink.inputs.populate(0, StrokeInput()).y
        val pageIndex = layout.pageIndexAt(firstY)
        if (pageIndex < 0) return null
        return Stroke(
            id = StrokeId.new(),
            pageId = doc.pages[pageIndex].id,
            tool = pen.type,
            colorArgb = pen.colorArgb,
            size = pen.size,
            points = InkAdapter.toPoints(ink.inputs, layout.pageTop(pageIndex)),
            createdAtMillis = System.currentTimeMillis(),
        )
    }

    private fun cancelStylusGesture() {
        strokeId?.let { inProgress.cancelStroke(it) }
        if (erasePage >= 0) listener.onEraseEnd()
        strokeId = null
        erasePage = -1
        clearLasso()
        stylusPointerId = NO_POINTER
    }

    private fun toWorld(x: Float, y: Float): FloatArray {
        documentView.worldToScreenMatrix(worldToScreen).invert(screenToWorld)
        return floatArrayOf(x, y).also(screenToWorld::mapPoints)
    }

    private fun displayColor(argb: Int): Int =
        colors?.let { InkAdapter.displayColor(argb, it.darkPaper, it.darkInk) } ?: argb

    private fun MotionEvent.isStylus(index: Int): Boolean {
        val type = getToolType(index)
        return type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
    }

    /** Eraser tip, or the stylus side button held while touching down (for pens without an eraser tip). */
    private fun MotionEvent.isEraserInput(index: Int): Boolean =
        getToolType(index) == MotionEvent.TOOL_TYPE_ERASER ||
            buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY) != 0

    private companion object {
        const val NO_POINTER = -1
        const val ERASER_RADIUS_DP = 10f
        const val TAP_TIMEOUT_MS = 300L

        /**
         * Lenovo Tab Pen Pro double tap: Bluetooth key with keyCode 601, observed on TB710FU (Android 16) via
         * getevent/logcat. Not a public Android constant, so it is listed explicitly; configurable in phase 5.
         */
        const val KEYCODE_LENOVO_PEN_DOUBLE_TAP = 601

        /** Standard stylus tail button (API 34+) plus known vendor double-tap keys. */
        val PEN_TOOL_SWITCH_KEYS = setOf(KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL, KEYCODE_LENOVO_PEN_DOUBLE_TAP)
    }
}
