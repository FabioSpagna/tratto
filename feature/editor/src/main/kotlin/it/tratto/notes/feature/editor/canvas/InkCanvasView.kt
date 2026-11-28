package it.tratto.notes.feature.editor.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.RectF
import android.util.Log
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnCancel
import androidx.core.animation.doOnEnd
import kotlin.math.abs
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
import it.tratto.notes.core.inkcodec.InkGestures
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.feature.editor.document.GestureErase
import it.tratto.notes.feature.editor.document.EraseTargets
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.core.data.SideButtonAction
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

    /**
     * A tap on a word of a text box, or a circle drawn around it: [screenX], [screenY] = just below the word,
     * [screen] = where its box is (both in view px), to open the word's menu or edit the text in place.
     */
    fun onWordTapped(id: TextBoxId, word: String, occurrence: Int, screenX: Float, screenY: Float, screen: TextBoxScreen)

    /** A scribble over words: erase these handwritten strokes and typed pieces (characters as shown, per box). */
    fun onEraseWords(pageId: PageId, strokeIds: Set<StrokeId>, pieces: Map<TextBoxId, List<IntRange>>)

    /** The eraser went over a piece of a text box (word, number, sign): [shown] = its characters as shown. */
    fun onErasePiece(id: TextBoxId, shown: IntRange)

    /** True when a long press at this page point would select a handwritten word. */
    fun hasWordAt(pageId: PageId, x: Float, y: Float): Boolean

    /** A pen or finger held still on the paper: selects the handwritten word there; false if there is none. */
    fun onLongPress(pageId: PageId, x: Float, y: Float): Boolean

    /** A selection handle dragged to a page point ([start]: the handle before the first word). */
    fun onSelectionHandle(start: Boolean, x: Float, y: Float)

    fun onSelectionHandleEnd()

    /** The selection dragged by ([dx], [dy]) page units. */
    fun onSelectionMoved(dx: Float, dy: Float)

    /** Where the selection is on screen (view px), or null when it is not in view: its action bar sits under it. */
    fun onSelectionScreen(rect: RectF?)

    /** A finger tap on empty paper (clears the selection). */
    fun onEmptyTap()

    /** Any pen or finger touching the page (closes the word bar: touching elsewhere means "not now"). */
    fun onPageTouched()
}

enum class PenMode { DRAW, ERASE, LASSO }

/** Where a text box is on screen (px) and the current zoom, so it can be edited in place. */
data class TextBoxScreen(val left: Float, val top: Float, val width: Float, val scale: Float)

/** What the stylus does right now. */
data class PenSettings(
    val type: ToolType,
    val colorArgb: Int,
    val size: Float,
    val mode: PenMode,
    /** A scribble over words erases them (settings). */
    val scribbleErase: Boolean = true,
    /** The eraser draws a loop and erases what it encloses. */
    val eraseArea: Boolean = false,
    /** What the side button held down does (settings). */
    val sideButton: SideButtonAction = SideButtonAction.ERASER,
    /** Color and size of the highlighter, for the side button in highlighter mode. */
    val highlighterArgb: Int = 0,
    val highlighterSize: Float = 0f,
    /** Exponent of the pressure curve (settings): 1 = raw pressure. */
    val pressureExponent: Float = 1f,
)

/** The tool a wet stroke is drawn with: remembered at pen down, used when the stroke is finished. */
private data class WetTool(val type: ToolType, val colorArgb: Int, val size: Float)

/**
 * Writing surface. Only stylus pointers write or erase (palm rejection: fingers and palms never leave marks);
 * fingers pan inside the page, pinch-zoom and turn pages (one page at a time, like paper). The wet stroke is drawn by [InProgressStrokesView] on the front buffer for
 * low latency; finished strokes are handed to [DocumentView].
 */
// InlinedApi: FLAG_CANCELED (API 33) and KEYCODE_STYLUS_BUTTON_TAIL (API 34) are plain int constants;
// on older Android versions the system simply never sends them, so reading them is safe.
@SuppressLint("ViewConstructor", "InlinedApi")
class InkCanvasView(context: Context, private val listener: CanvasListener) :
    FrameLayout(context), InProgressStrokesFinishedListener {

    private val documentView = DocumentView(context)
    /** The leaf being turned: a second view of one page, rotated on the spine by the hardware renderer. */
    private val leafView = DocumentView(context).apply { visibility = GONE }
    private var currentPage = 0
    private var turn: PageTurn? = null
    private var turnAnimator: ValueAnimator? = null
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
    private var lassoErasing = false

    // Pen tap on typed text: opens it for editing instead of leaving a dot
    private var penDownX = 0f
    private var penDownY = 0f
    private var penDownTime = 0L
    private var penOverText = false
    /** When the pen last left the screen after writing: taps right after are "i" dots and accents, not selections. */
    private var lastPenUpTime = 0L
    private var pressure = PressureMapping(1f)
    private val wetTools = HashMap<InProgressStrokeId, WetTool>()

    // The wet stroke in page coordinates, to show live what a scribble will erase
    private var wetPage = -1
    private val wetXs = ArrayList<Float>()
    private val wetYs = ArrayList<Float>()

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
        addView(leafView, LayoutParams(match, match))
        addView(inProgress, LayoutParams(match, match))
        documentView.onlyPage = currentPage
        leafView.cameraDistance = LEAF_CAMERA_DISTANCE * resources.displayMetrics.density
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
        set(value) {
            val pages = documentView.documentLayout()
            if (height > 0 && pages.width > 0f) showPage(pages.pageIndexAt(value.top + height / 2f / value.scale(width, pages.width)))
            applyCamera(value)
        }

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
        if (newPen.pressureExponent != pressure.exponent) {
            pressure = PressureMapping(newPen.pressureExponent)
            documentView.pressure = pressure
            leafView.pressure = pressure
        }
        colors = newColors
        if (selection?.strokeIds != this.selection?.strokeIds) documentView.selectionOffset = null
        this.selection = selection
        documentView.selection = selection
        if (newDocument !== document) {
            document = newDocument
            documentView.setDocument(newDocument, newColors)
            leafView.setDocument(newDocument, newColors)
            showPage(currentPage.coerceIn(0, (newDocument.pages.size - 1).coerceAtLeast(0)))
            applyCamera(documentView.camera) // the document may have grown: re-clamp
        } else {
            documentView.setDocument(newDocument, newColors)
            leafView.setDocument(newDocument, newColors)
        }
        reportSelectionScreen()
    }

    /** Scrolls to [pageIndex] and highlights [bounds] (minX, minY, maxX, maxY in page coordinates), e.g. a search hit. */
    fun focusOn(pageIndex: Int, bounds: List<Float>) {
        val doc = document ?: return
        val page = doc.pages.getOrNull(pageIndex) ?: return
        val layout = documentView.documentLayout()
        documentView.highlight = SelectionBox(page.id, Bounds(bounds[0], bounds[1], bounds[2], bounds[3]))
        val visibleHeight = if (height > 0) height / documentView.scale() else 0f
        showPage(pageIndex)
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
        // Text editing or a menu may have taken the focus: the pen double tap (a key event) must reach the canvas.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!hasFocus()) requestFocus()
            listener.onPageTouched()
        }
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
            turnAnimator?.end() // a page still falling lands at once: the pen writes on the page in view
            if (fingerGesture == FingerGesture.TURN) cancelTurn()
            fingerGesture = FingerGesture.PAN
            lastFingerCount = 0 // the pen takes over any finger navigation
            tapCandidate = false
            removeCallbacks(longPress)
            stylusPointerId = event.getPointerId(index)
            requestUnbufferedDispatch(event)
            penOverText = false
            if (drag != Drag.NONE) endDrag() // the pen takes over from a finger dragging the selection
            if (beginSelectionDrag(event.getX(index), event.getY(index))) {
                dragPointerId = stylusPointerId
                return
            }
            if (selection != null) listener.onEmptyTap() // writing elsewhere ends the selection
            when {
                (pen.mode == PenMode.ERASE || event.isEraserInput(index)) && pen.eraseArea -> startLasso(event, index, erasing = true)
                pen.mode == PenMode.ERASE || event.isEraserInput(index) -> startErase(event, index)
                event.isSideButton() && pen.sideButton == SideButtonAction.HIGHLIGHTER ->
                    startStroke(event, WetTool(ToolType.HIGHLIGHTER, pen.highlighterArgb, pen.highlighterSize))
                pen.mode == PenMode.LASSO -> startLasso(event, index, erasing = false)
                else -> {
                    penDownX = event.getX(index)
                    penDownY = event.getY(index)
                    penDownTime = event.eventTime
                    penOverText = event.eventTime - lastPenUpTime > WRITING_PAUSE_MS && isOnWord(penDownX, penDownY)
                    startStroke(event)
                    postDelayed(holdCheck, HOLD_RING_DELAY_MS)
                }
            }
        } else if (stylusPointerId == NO_POINTER) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) tapPointerId = event.getPointerId(index)
            if (event.actionMasked == MotionEvent.ACTION_DOWN && beginSelectionDrag(event.getX(index), event.getY(index))) {
                dragPointerId = tapPointerId
                tapCandidate = false
                removeCallbacks(longPress)
                return
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) fingerGesture = FingerGesture.UNDECIDED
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
        if (drag != Drag.NONE) {
            val pointer = event.findPointerIndex(dragPointerId)
            if (pointer >= 0) dragTo(event.getX(pointer), event.getY(pointer))
            return
        }
        if (stylusPointerId != NO_POINTER) {
            val index = event.findPointerIndex(stylusPointerId)
            if (index < 0) return
            val id = strokeId
            if (id != null) {
                // The prediction is a new event owned here: recycled with its curved copy.
                val predicted = predictor.predict()
                try {
                    pressure.with(event) { curved ->
                        val curvedPrediction = predicted?.let(pressure::curved)
                        inProgress.addToStroke(curved, stylusPointerId, id, curvedPrediction)
                        if (curvedPrediction !== predicted) curvedPrediction?.recycle()
                    }
                } finally {
                    predicted?.recycle()
                }
                if (hypot(event.getX(index) - penDownX, event.getY(index) - penDownY) > touchSlop) {
                    penOverText = false
                    cancelHold()
                }
                trackWet(event.getX(index), event.getY(index))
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
        val lastFinger = stylusPointerId == NO_POINTER && event.actionMasked == MotionEvent.ACTION_UP
        if (drag != Drag.NONE && pointerId == dragPointerId) {
            endDrag()
            if (pointerId == stylusPointerId) {
                cancelHold()
                strokeId?.let { cancelWet(it, event) }
                strokeId = null
                stylusPointerId = NO_POINTER
            }
            if (lastFinger) lastFingerCount = 0 else resetFingerTracking(event, excludeIndex = index)
            return
        }
        if (pointerId == stylusPointerId) {
            cancelHold()
            val canceled = event.flags and MotionEvent.FLAG_CANCELED != 0 // palm detected by the system
            val id = strokeId
            when {
                id != null && canceled -> cancelWet(id, event)
                id != null && isPenTapOnText(event) -> {
                    cancelWet(id, event)
                    onTap(event.getX(index), event.getY(index), exact = true)
                }
                id != null -> {
                    pressure.with(event) { inProgress.finishStroke(it, pointerId, id) }
                    lastPenUpTime = event.eventTime
                }
                erasePage >= 0 -> listener.onEraseEnd()
                lassoPage >= 0 && !canceled -> finishLasso()
            }
            strokeId = null
            erasePage = -1
            clearLasso()
            clearWet()
            stylusPointerId = NO_POINTER
        } else if (stylusPointerId == NO_POINTER) {
            val isTap = tapCandidate && event.actionMasked == MotionEvent.ACTION_UP &&
                event.eventTime - tapDownTime < TAP_TIMEOUT_MS
            tapCandidate = false
            removeCallbacks(longPress)
            if (isTap) onTap(event.x, event.y)
            if (event.actionMasked == MotionEvent.ACTION_UP && fingerGesture == FingerGesture.TURN) releaseTurn(event)
            resetFingerTracking(event, excludeIndex = index)
        }
    }

    // --- Turning pages (one page at a time, like paper) ---

    private enum class FingerGesture { UNDECIDED, PAN, TURN }

    private var fingerGesture = FingerGesture.UNDECIDED

    /**
     * One finger moving sideways on a page that fits the width turns the page; otherwise it pans. Returns true
     * while the gesture belongs to the page turn (or is not decided yet).
     */
    private fun turnGesture(event: MotionEvent): Boolean {
        val dx = event.x - tapDownX
        val dy = event.y - tapDownY
        if (fingerGesture == FingerGesture.UNDECIDED) {
            if (hypot(dx, dy) < touchSlop) return true
            val sideways = abs(dx) > abs(dy) * TURN_SLOPE && documentView.camera.zoom <= TURN_MAX_ZOOM
            fingerGesture = if (sideways && startTurn(forward = dx < 0)) FingerGesture.TURN else FingerGesture.PAN
            Log.d(TAG, "finger gesture $fingerGesture dx=$dx dy=$dy zoom=${documentView.camera.zoom} page=$currentPage")
            if (fingerGesture == FingerGesture.PAN) resetFingerTracking(event)
        }
        if (fingerGesture != FingerGesture.TURN) return false
        turn?.let { setTurnProgress(it, (abs(dx) / (width * TURN_DISTANCE)).coerceIn(0f, 1f)) }
        return true
    }

    /** Prepares the leaf: forward, the current page lifts off the next one; backward, the previous one comes down. */
    private fun startTurn(forward: Boolean): Boolean {
        val doc = document ?: return false
        val to = currentPage + if (forward) 1 else -1
        if (to !in doc.pages.indices) return false
        turnAnimator?.end()
        val layout = documentView.documentLayout()
        val from = documentView.camera
        val target = from.copy(top = layout.pageTop(to) - Camera.MARGIN)
        val s = documentView.scale()
        leafView.camera = if (forward) from else target
        leafView.onlyPage = if (forward) currentPage else to
        leafView.pivotX = -from.left * s // the spine: the left edge of the page
        leafView.pivotY = height / 2f
        leafView.setLayerType(LAYER_TYPE_HARDWARE, null)
        leafView.visibility = VISIBLE
        val pageTurn = PageTurn(currentPage, to, forward, from, target)
        Log.d(TAG, "turn ${if (forward) "forward" else "back"} $currentPage -> $to")
        turn = pageTurn
        if (forward) {
            showPage(to)
            applyCamera(target)
        }
        setTurnProgress(pageTurn, 0f)
        return true
    }

    private fun setTurnProgress(pageTurn: PageTurn, progress: Float) {
        pageTurn.progress = progress
        val lifted = if (pageTurn.forward) progress else 1f - progress
        leafView.rotationY = -MAX_LEAF_ANGLE * lifted
    }

    /** Lifting the finger: the page falls the way it was going (past a third, or flicked), else back. */
    private fun releaseTurn(event: MotionEvent) {
        val pageTurn = turn ?: return
        val flicked = event.eventTime - tapDownTime < FLICK_MS &&
            abs(event.x - tapDownX) > FLICK_DISTANCE_DP * resources.displayMetrics.density
        val commit = pageTurn.progress >= COMMIT_PROGRESS || flicked
        val target = if (commit) 1f else 0f
        turnAnimator = ValueAnimator.ofFloat(pageTurn.progress, target).apply {
            duration = (TURN_MS * abs(target - pageTurn.progress)).toLong().coerceAtLeast(1L)
            interpolator = DecelerateInterpolator()
            addUpdateListener { setTurnProgress(pageTurn, it.animatedValue as Float) }
            doOnEnd { endTurn(pageTurn, commit) }
            start()
        }
    }

    private fun endTurn(pageTurn: PageTurn, committed: Boolean) {
        if (turn !== pageTurn) return
        Log.d(TAG, "turn ${pageTurn.from} -> ${pageTurn.to} ${if (committed) "done" else "back"}")
        turn = null
        turnAnimator = null
        val (page, camera) = when {
            pageTurn.forward && !committed -> pageTurn.from to pageTurn.fromCamera
            !pageTurn.forward && committed -> pageTurn.to to pageTurn.toCamera
            else -> null to null
        }
        if (page != null && camera != null) {
            showPage(page)
            applyCamera(camera)
        }
        leafView.visibility = GONE
        leafView.rotationY = 0f
        leafView.setLayerType(LAYER_TYPE_NONE, null)
        reportVisiblePage()
    }

    /** A page turn back to where it started (another finger or the pen arrived). */
    private fun cancelTurn() {
        val pageTurn = turn ?: return
        turnAnimator?.cancel()
        endTurn(pageTurn, committed = false)
    }

    private fun showPage(index: Int) {
        currentPage = index
        documentView.onlyPage = index
    }

    /** Exactly on a word of the text (no margin): writing next to the text never selects it. */
    private fun isOnWord(x: Float, y: Float): Boolean {
        val world = toWorld(x, y)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        return pageIndex >= 0 && documentView.wordAt(pageIndex, world[0], world[1] - layout.pageTop(pageIndex), exact = true) != null
    }

    private fun isPenTapOnText(event: MotionEvent): Boolean =
        penOverText && event.eventTime - penDownTime < TAP_TIMEOUT_MS

    private fun startStroke(event: MotionEvent, tool: WetTool = WetTool(pen.type, pen.colorArgb, pen.size)) {
        val brush = InkAdapter.brush(tool.type, displayColor(tool.colorArgb), tool.size)
        documentView.worldToScreenMatrix(worldToScreen).invert(screenToWorld)
        strokeId = pressure.with(event) { inProgress.startStroke(it, stylusPointerId, brush, screenToWorld) }
            .also { wetTools[it] = tool }
        val x = event.getX(event.actionIndex)
        val y = event.getY(event.actionIndex)
        wetPage = documentView.documentLayout().pageIndexAt(toWorld(x, y)[1])
        wetXs.clear()
        wetYs.clear()
        trackWet(x, y)
    }

    /** Adds a wet point and, every few points, shows which words the scribble being drawn would erase. */
    private fun trackWet(x: Float, y: Float) {
        if (wetPage < 0 || !pen.scribbleErase || pen.type == ToolType.HIGHLIGHTER) return
        val world = toWorld(x, y)
        wetXs += world[0]
        wetYs += world[1] - documentView.documentLayout().pageTop(wetPage)
        if (wetXs.size % PREVIEW_EVERY != 0) return
        val page = document?.pages?.getOrNull(wetPage) ?: return
        val points = StrokePoints(wetXs.toFloatArray(), wetYs.toFloatArray(), LongArray(wetXs.size))
        documentView.erasePreview = scribbleTargets(points, wetPage)?.takeUnless { it.isEmpty }?.let { ErasePreview(page.id, it.areas) }
    }

    private fun clearWet() {
        wetPage = -1
        wetXs.clear()
        wetYs.clear()
        documentView.erasePreview = null
    }

    /** What a stroke shaped as a scribble would erase on the page, or null when it is not a scribble. */
    private fun scribbleTargets(points: StrokePoints, pageIndex: Int): EraseTargets? {
        val doc = document ?: return null
        val page = doc.pages.getOrNull(pageIndex) ?: return null
        val bounds = InkGestures.scribble(points) ?: return null
        return GestureErase.scribble(bounds, doc.strokesOf(page.id), documentView.piecesOn(pageIndex))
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

    /** A loop: selects (lasso tool) or, [erasing] with the eraser in area mode, erases what it encloses. */
    private fun startLasso(event: MotionEvent, index: Int, erasing: Boolean) {
        val world = toWorld(event.getX(index), event.getY(index))
        lassoPage = documentView.documentLayout().pageIndexAt(world[1])
        lassoErasing = erasing
        documentView.lassoErasing = erasing
        lassoPoints.clear()
        addLassoPoint(event.getX(index), event.getY(index))
    }

    private fun addLassoPoint(x: Float, y: Float) {
        val world = toWorld(x, y)
        lassoPoints += world[0]
        lassoPoints += world[1]
        documentView.lasso = lassoPoints
        if (lassoErasing && lassoPoints.size % (2 * AREA_PREVIEW_EVERY) == 0) {
            val page = document?.pages?.getOrNull(lassoPage) ?: return
            documentView.erasePreview = areaTargets()?.takeUnless { it.isEmpty }?.let { ErasePreview(page.id, it.areas) }
        }
    }

    /** The loop in page coordinates. */
    private fun lassoPolygon(): FloatArray {
        val top = documentView.documentLayout().pageTop(lassoPage)
        return FloatArray(lassoPoints.size) { i -> if (i % 2 == 0) lassoPoints[i] else lassoPoints[i] - top }
    }

    private fun areaTargets(): EraseTargets? {
        val page = document?.pages?.getOrNull(lassoPage) ?: return null
        return GestureErase.area(lassoPolygon(), requireNotNull(document).strokesOf(page.id), documentView.piecesOn(lassoPage))
    }

    private fun finishLasso() {
        val doc = document ?: return
        val page = doc.pages.getOrNull(lassoPage) ?: return
        if (!lassoErasing) return listener.onLasso(page.id, lassoPolygon())
        val targets = areaTargets()?.takeUnless { it.isEmpty } ?: return
        listener.onEraseWords(page.id, targets.strokes.mapTo(HashSet()) { it.id }, targets.pieces)
    }

    private fun clearLasso() {
        lassoPage = -1
        lassoPoints.clear()
        documentView.lasso = null
        documentView.erasePreview = null
    }

    private fun onLongPressed() {
        if (!tapCandidate || stylusPointerId != NO_POINTER) return
        tapCandidate = false
        val doc = document ?: return
        val world = toWorld(tapDownX, tapDownY)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        val page = doc.pages.getOrNull(pageIndex) ?: return
        val x = world[0]
        val y = world[1] - layout.pageTop(pageIndex)
        if (listener.onLongPress(page.id, x, y)) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            dragPointerId = tapPointerId
            startDrag(Drag.END_HANDLE, x, y) // keep the finger down and slide to select more words
            return
        }
        val typed = documentView.wordAt(pageIndex, x, y) ?: return
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        reportWord(typed, pageIndex)
    }

    // --- Pen held still on a word: selects it ---

    private val holdCheck = Runnable { startHoldRing() }
    private var holdAnimator: ValueAnimator? = null

    /** The pen stayed still for a moment: if a word is under it, a ring fills up and, when full, the word is selected. */
    private fun startHoldRing() {
        if (strokeId == null) return
        val doc = document ?: return
        val world = toWorld(penDownX, penDownY)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        val page = doc.pages.getOrNull(pageIndex) ?: return
        val x = world[0]
        val y = world[1] - layout.pageTop(pageIndex)
        val typed = documentView.wordAt(pageIndex, x, y, exact = true)
        if (typed == null && !listener.hasWordAt(page.id, x, y)) return
        var canceled = false
        holdAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = HOLD_MS - HOLD_RING_DELAY_MS
            addUpdateListener { documentView.pressRing = PressRing(page.id, x, y, it.animatedFraction) }
            doOnCancel { canceled = true }
            doOnEnd {
                documentView.pressRing = null
                if (!canceled) penHeld(pageIndex, x, y, typed)
            }
            start()
        }
    }

    private fun cancelHold() {
        removeCallbacks(holdCheck)
        holdAnimator?.cancel()
        holdAnimator = null
        documentView.pressRing = null
    }

    /** The dot under the pen is dropped; a typed word opens its bar, a handwritten one is selected (slide to extend). */
    private fun penHeld(pageIndex: Int, x: Float, y: Float, typed: WordHit?) {
        holdAnimator = null
        val id = strokeId ?: return
        val page = document?.pages?.getOrNull(pageIndex) ?: return
        cancelWet(id)
        strokeId = null
        clearWet()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        when {
            typed != null -> reportWord(typed, pageIndex)
            listener.onLongPress(page.id, x, y) -> {
                dragPointerId = stylusPointerId
                startDrag(Drag.END_HANDLE, x, y)
            }
        }
    }

    // --- Selection: handles and moving ---

    private enum class Drag { NONE, START_HANDLE, END_HANDLE, MOVE }

    private var drag = Drag.NONE
    /** The pointer that drags the selection (pen or one finger). */
    private var dragPointerId = NO_POINTER
    /** The finger that went down first, which a long press turns into a selection drag. */
    private var tapPointerId = NO_POINTER
    private var dragFromX = 0f
    private var dragFromY = 0f
    private var selection: SelectionBox? = null
    private var reportedSelection: RectF? = null
    private val handleTouchPx = HANDLE_TOUCH_DP * resources.displayMetrics.density

    /** A pen or finger down on the selection: on a handle it drags that handle, inside it moves the selection. */
    private fun beginSelectionDrag(x: Float, y: Float): Boolean {
        val box = selection?.takeIf { pageIndexOf(it.pageId) == currentPage } ?: return false
        val words = box.words
        val kind = when {
            words != null && nearScreen(x, y, words.first().minX, words.first().minY) -> Drag.START_HANDLE
            words != null && nearScreen(x, y, words.last().maxX, words.last().maxY) -> Drag.END_HANDLE
            screenRect(box).apply { inset(-handleTouchPx / 2, -handleTouchPx / 2) }.contains(x, y) -> Drag.MOVE
            else -> return false
        }
        val page = toPage(x, y)
        startDrag(kind, page[0], page[1])
        return true
    }

    private fun startDrag(kind: Drag, pageX: Float, pageY: Float) {
        drag = kind
        dragFromX = pageX
        dragFromY = pageY
    }

    private fun dragTo(x: Float, y: Float) {
        val page = toPage(x, y)
        when (drag) {
            Drag.START_HANDLE, Drag.END_HANDLE -> listener.onSelectionHandle(drag == Drag.START_HANDLE, page[0], page[1])
            Drag.MOVE -> {
                documentView.selectionOffset = (page[0] - dragFromX) to (page[1] - dragFromY)
                reportSelectionScreen()
            }
            Drag.NONE -> Unit
        }
    }

    /** A move shorter than the touch slop is no move. The offset stays until the moved selection is rendered. */
    private fun endDrag() {
        when (drag) {
            Drag.START_HANDLE, Drag.END_HANDLE -> listener.onSelectionHandleEnd()
            Drag.MOVE -> {
                val (dx, dy) = documentView.selectionOffset ?: (0f to 0f)
                if (hypot(dx, dy) * documentView.scale() > touchSlop) listener.onSelectionMoved(dx, dy) else documentView.selectionOffset = null
            }
            Drag.NONE -> Unit
        }
        drag = Drag.NONE
    }

    /** Tells the host where the selection is on screen (px), so its action bar can sit right under it. */
    private fun reportSelectionScreen() {
        val rect = selection?.takeIf { pageIndexOf(it.pageId) == currentPage }?.let(::screenRect)
        if (rect == reportedSelection) return
        reportedSelection = rect
        listener.onSelectionScreen(rect)
    }

    private fun screenRect(box: SelectionBox): RectF {
        val (dx, dy) = documentView.selectionOffset ?: (0f to 0f)
        val topLeft = toScreen(box.bounds.minX + dx, box.bounds.minY + dy)
        val bottomRight = toScreen(box.bounds.maxX + dx, box.bounds.maxY + dy)
        return RectF(topLeft[0], topLeft[1], bottomRight[0], bottomRight[1])
    }

    private fun nearScreen(x: Float, y: Float, pageX: Float, pageY: Float): Boolean =
        toScreen(pageX, pageY).let { hypot(it[0] - x, it[1] - y) <= handleTouchPx }

    private fun pageIndexOf(id: PageId): Int = document?.pages?.indexOfFirst { it.id == id } ?: -1

    /** A screen point in the coordinates of the page in view. */
    private fun toPage(x: Float, y: Float): FloatArray =
        toWorld(x, y).also { it[1] -= documentView.documentLayout().pageTop(currentPage) }

    /** A point of the page in view, on screen (px). */
    private fun toScreen(pageX: Float, pageY: Float): FloatArray {
        val s = documentView.scale()
        val camera = documentView.camera
        return floatArrayOf((pageX - camera.left) * s, (documentView.documentLayout().pageTop(currentPage) + pageY - camera.top) * s)
    }

    private fun onTap(x: Float, y: Float, exact: Boolean = false) {
        val world = toWorld(x, y)
        val layout = documentView.documentLayout()
        val pageIndex = layout.pageIndexAt(world[1])
        documentView.highlight = null
        if (pageIndex < 0) return listener.onEmptyTap()
        val pageTop = layout.pageTop(pageIndex)
        val word = documentView.wordAt(pageIndex, world[0], world[1] - pageTop, exact)
        if (word != null) return reportWord(word, pageIndex)
        val box = documentView.textBoxAt(pageIndex, world[0], world[1] - pageTop) ?: return listener.onEmptyTap()
        listener.onTextBoxTapped(box, screenOf(box, pageIndex))
    }

    private fun reportWord(word: WordHit, pageIndex: Int) {
        val s = documentView.scale()
        val camera = documentView.camera
        val pageTop = documentView.documentLayout().pageTop(pageIndex)
        listener.onWordTapped(
            word.boxId, word.word, word.occurrence,
            screenX = (word.bounds.minX - camera.left) * s,
            screenY = (pageTop + word.bounds.maxY - camera.top) * s,
            screen = screenOf(word.boxId, pageIndex),
        )
    }

    /** Where a text box is on screen (px) and the zoom, so it can be edited in place. */
    private fun screenOf(id: TextBoxId, pageIndex: Int): TextBoxScreen {
        val doc = requireNotNull(document)
        val tb = doc.textBoxesOf(doc.pages[pageIndex].id).first { it.id == id }
        val s = documentView.scale()
        val pageTop = documentView.documentLayout().pageTop(pageIndex)
        return TextBoxScreen(
            left = (tb.x - documentView.camera.left) * s,
            top = (pageTop + tb.y - documentView.camera.top) * s,
            width = tb.width * s,
            scale = s,
        )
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
        documentView.wordsTouching(erasePage, world[0], world[1] - pageTop, eraserRadiusPx / documentView.scale())
            .forEach { listener.onErasePiece(it.first, it.second) }
    }

    /** One- or two-finger navigation: pan with the focus point, pinch to zoom around it. */
    private fun navigate(event: MotionEvent) {
        val fingers = event.pointerCount
        if (fingers != lastFingerCount) {
            if (fingers > 1 && fingerGesture == FingerGesture.TURN) cancelTurn()
            if (fingers > 1) fingerGesture = FingerGesture.PAN
            resetFingerTracking(event)
            return
        }
        if (fingers == 1 && turnGesture(event)) return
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
        val page = document?.pages?.getOrNull(currentPage)
        val clamped = if (page == null) camera else camera.clamped(width, height, layout.width, page.height, layout.pageTop(currentPage))
        documentView.camera = clamped
        listener.onCameraChanged(clamped)
        reportVisiblePage()
        reportSelectionScreen()
    }

    private fun reportVisiblePage() {
        val doc = document ?: return
        val index = currentPage
        if (index != lastVisiblePage) {
            Log.d(TAG, "visible page $index of ${doc.pages.size}")
            lastVisiblePage = index
            listener.onVisiblePageChanged(index, doc.pages.size)
        }
    }

    /** Hands finished wet strokes to the document: prepared in the same frame to avoid any flicker. */
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, InkStroke>) {
        val doc = document
        if (doc != null) {
            strokes.forEach { (id, ink) -> toDomain(ink, wetTools.remove(id) ?: WetTool(pen.type, pen.colorArgb, pen.size), doc)?.let { stroke ->
                if (scribbled(stroke, doc) || circledWord(stroke, doc)) return@let
                documentView.prepare(stroke)
                listener.onStrokeFinished(stroke)
            } }
        }
        documentView.invalidate()
        inProgress.removeFinishedStrokes(strokes.keys)
    }

    /** A scribble over words erases them instead of becoming ink. */
    private fun scribbled(stroke: Stroke, doc: EditorDocument): Boolean {
        if (!pen.scribbleErase || stroke.tool == ToolType.HIGHLIGHTER) return false
        val pageIndex = doc.pages.indexOfFirst { it.id == stroke.pageId }
        val targets = scribbleTargets(stroke.points, pageIndex)?.takeUnless { it.isEmpty } ?: return false
        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        listener.onEraseWords(stroke.pageId, targets.strokes.mapTo(HashSet()) { it.id }, targets.pieces)
        return true
    }

    /** A circle drawn around a word of the text opens that word's menu instead of becoming ink. */
    private fun circledWord(stroke: Stroke, doc: EditorDocument): Boolean {
        val polygon = SelectionGeometry.loop(stroke.points) ?: return false
        val pageIndex = doc.pages.indexOfFirst { it.id == stroke.pageId }
        val word = documentView.wordInside(pageIndex, polygon) ?: return false
        reportWord(word, pageIndex)
        return true
    }

    /** Drops the wet stroke [id] without keeping it. */
    private fun cancelWet(id: InProgressStrokeId, event: MotionEvent? = null) {
        inProgress.cancelStroke(id, event)
        wetTools.remove(id)
    }

    private fun toDomain(ink: InkStroke, tool: WetTool, doc: EditorDocument): Stroke? {
        if (ink.inputs.size == 0) return null
        val layout = documentView.documentLayout()
        val firstY = ink.inputs.populate(0, StrokeInput()).y
        val pageIndex = layout.pageIndexAt(firstY)
        if (pageIndex < 0) return null
        return Stroke(
            id = StrokeId.new(),
            pageId = doc.pages[pageIndex].id,
            tool = tool.type,
            colorArgb = tool.colorArgb,
            size = tool.size,
            points = InkAdapter.toPoints(ink.inputs, layout.pageTop(pageIndex), pressure),
            createdAtMillis = System.currentTimeMillis(),
        )
    }

    private fun cancelStylusGesture() {
        cancelHold()
        if (drag != Drag.NONE) {
            if (drag != Drag.MOVE) listener.onSelectionHandleEnd()
            documentView.selectionOffset = null
            drag = Drag.NONE
        }
        strokeId?.let { cancelWet(it) }
        if (erasePage >= 0) listener.onEraseEnd()
        strokeId = null
        erasePage = -1
        clearLasso()
        clearWet()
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

    /** Eraser tip, or the side button held while touching down when it is set to erase (pens without an eraser tip). */
    private fun MotionEvent.isEraserInput(index: Int): Boolean =
        getToolType(index) == MotionEvent.TOOL_TYPE_ERASER || (isSideButton() && pen.sideButton == SideButtonAction.ERASER)

    private fun MotionEvent.isSideButton(): Boolean =
        buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY) != 0

    private companion object {
        const val NO_POINTER = -1
        const val TAG = "TrattoCanvas"
        /** Sideways movement must dominate this much to turn a page rather than pan. */
        const val TURN_SLOPE = 1.5f
        /** Pages turn only when not zoomed in (zoomed in, one finger pans across the page). */
        const val TURN_MAX_ZOOM = 1.05f
        /** Share of the view width the finger travels for a full turn. */
        const val TURN_DISTANCE = 0.6f
        const val COMMIT_PROGRESS = 0.33f
        const val FLICK_MS = 250L
        const val FLICK_DISTANCE_DP = 60f
        const val TURN_MS = 320L
        const val MAX_LEAF_ANGLE = 90f
        /** Perspective of the turning leaf: far enough that it does not look distorted. */
        const val LEAF_CAMERA_DISTANCE = 6_000f
        const val ERASER_RADIUS_DP = 10f
        /** The scribble preview is recomputed every this many wet points. */
        const val PREVIEW_EVERY = 4
        /** The area-eraser preview is recomputed every this many loop points (it tests every stroke inside). */
        const val AREA_PREVIEW_EVERY = 8
        const val TAP_TIMEOUT_MS = 300L
        /** Pen held still this long on a word selects it; the ring appears after [HOLD_RING_DELAY_MS]. */
        const val HOLD_MS = 550L
        const val HOLD_RING_DELAY_MS = 200L
        /** Touch radius of a selection handle. */
        const val HANDLE_TOUCH_DP = 28f
        const val WRITING_PAUSE_MS = 1_200L

        /**
         * Lenovo Tab Pen Pro double tap: Bluetooth key with keyCode 601, observed on TB710FU (Android 16) via
         * getevent/logcat. Not a public Android constant, so it is listed explicitly; configurable in phase 5.
         */
        const val KEYCODE_LENOVO_PEN_DOUBLE_TAP = 601

        /** Same gesture as sent by later Lenovo firmware (TB710FU, 2026-11-26): 612, then the system adds a PASTE. */
        const val KEYCODE_LENOVO_PEN_DOUBLE_TAP_2 = 612

        /** Standard stylus tail button (API 34+) plus known vendor double-tap keys. */
        val PEN_TOOL_SWITCH_KEYS = setOf(KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL, KEYCODE_LENOVO_PEN_DOUBLE_TAP, KEYCODE_LENOVO_PEN_DOUBLE_TAP_2)
    }
}

/** A page being turned from [from] to [to]; the cameras frame each page, [progress] 0 (start) … 1 (turned). */
private class PageTurn(val from: Int, val to: Int, val forward: Boolean, val fromCamera: Camera, val toCamera: Camera) {
    var progress = 0f
}
