package it.tratto.notes.feature.editor

import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.data.NotebookContentRepository
import it.tratto.notes.core.data.NotebookRepository
import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.data.DoubleTapAction
import it.tratto.notes.core.data.PressureCurve
import it.tratto.notes.core.data.SideButtonAction
import it.tratto.notes.core.data.PenPreferences
import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.inkcodec.InkGestures
import it.tratto.notes.core.inkcodec.SelectionGeometry
import it.tratto.notes.core.model.Bounds
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.recognition.HandwritingRecognizer
import it.tratto.notes.core.recognition.IndexScheduler
import it.tratto.notes.core.recognition.ModelState
import it.tratto.notes.core.recognition.TextCorrector
import it.tratto.notes.core.model.NotebookId
import it.tratto.notes.core.model.Page
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Ruling
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.core.model.Words
import it.tratto.notes.feature.editor.document.Camera
import it.tratto.notes.feature.editor.document.Edit
import it.tratto.notes.feature.editor.document.EditorDocument
import it.tratto.notes.feature.editor.document.EraseSession
import it.tratto.notes.feature.editor.document.EraserMode
import it.tratto.notes.feature.editor.document.UndoHistory
import it.tratto.notes.feature.editor.tools.EditorTool
import it.tratto.notes.feature.editor.tools.ToolState
import it.tratto.notes.feature.editor.tools.restoredFrom
import it.tratto.notes.feature.editor.tools.toPenSetup
import it.tratto.notes.core.export.NotebookExporter
import it.tratto.notes.core.export.TextBoxMetrics
import it.tratto.notes.core.model.Markdown
import it.tratto.notes.feature.editor.text.ConvertedLine
import it.tratto.notes.feature.editor.text.DrawingFilter
import it.tratto.notes.feature.editor.text.HandwritingProfile
import it.tratto.notes.feature.editor.text.PenCorrection
import it.tratto.notes.feature.editor.text.TextPlacement
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorUiState(
    val document: EditorDocument = EditorDocument(emptyList()),
    val title: String = "",
    val loading: Boolean = true,
    val tools: ToolState = ToolState(),
    /** Page whose history undo/redo act on: the page last edited. */
    val activePageId: PageId? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val toolbarCollapsed: Boolean = false,
    val selection: Selection? = null,
    val modelState: ModelState = ModelState.Unknown,
    val recognitionLanguage: String = "",
    /** The user must confirm the language model download (it needs network). */
    val askModelDownload: Boolean = false,
    val recognizing: Boolean = false,
    val editingTextBox: TextBox? = null,
    /** Live text of the box being edited in place. */
    val textDraft: String = "",
    /** Characters of [textDraft] selected when editing starts (a word picked from its menu), null = cursor at the end. */
    val textSelection: IntRange? = null,
    val message: EditorMessage? = null,
    val autoConvert: Boolean = false,
    /** A scribble over words deletes them. */
    val scribbleToErase: Boolean = true,
    val sideButton: SideButtonAction = SideButtonAction.ERASER,
    val pressureCurve: PressureCurve = PressureCurve.NORMAL,
    /** Ink colors picked freely, most recent first. */
    val recentColors: List<Int> = emptyList(),
    /** Words a scribble just deleted: a short notice offers "Undo". */
    val erased: ErasedNotice? = null,
    /** Sheet color only (the UI follows the system theme). */
    val paper: PaperTheme = PaperTheme.SYSTEM,
    /** A file ready to be shared with the Android share sheet. */
    val share: ShareRequest? = null,
    /** The underlined word the user tapped, with its other readings. */
    val doubt: DoubtMenu? = null,
    /** What the recognizer reads in the line being written (auto-convert), shown faintly above it. */
    val livePreview: LivePreview? = null,
)

/**
 * Handwriting over typed text waiting for the pen to pause: it replaces the words under it, or, after a caret
 * ([caretId]), goes in at [insertion]. [area] = where more strokes still belong to it.
 */
private data class PendingCorrection(
    val pageId: PageId,
    val boxId: TextBoxId,
    val strokeIds: List<StrokeId>,
    val area: Bounds,
    val insertion: PenCorrection.Insertion? = null,
    val caretId: StrokeId? = null,
    /** The box text when the correction started: an insertion point is only valid in that text. */
    val boxText: String = "",
)

/** [words] just deleted by a scribble; [id] tells two notices with the same count apart. */
data class ErasedNotice(val words: Int, val id: Long)

/** Live reading of the line being written: [bounds] = the handwriting, page units. */
data class LivePreview(val pageId: PageId, val bounds: Bounds, val text: String)

/** The end of [box] from [textStart]: the text of the handwritten line [strokes] ([bounds]), converted last. */
private data class ConvertedTail(val pageId: PageId, val box: TextBox, val textStart: Int, val strokes: List<Stroke>, val bounds: Bounds)

/** Menu for a doubtful word: [occurrence] counts [word] in the box text; [canRestore] = its handwriting is kept. */
data class DoubtMenu(
    val boxId: TextBoxId,
    val word: String,
    val occurrence: Int,
    val alternatives: List<String>,
    val canRestore: Boolean,
    /** Underlined: "OK" removes the underline. */
    val doubtful: Boolean = true,
)

enum class ExportKind { PAGE_PDF, NOTEBOOK_PDF, TEXT }

data class ShareRequest(val path: String, val mimeType: String)

/** Short notices shown to the user (localized in the UI). */
enum class EditorMessage { NOTHING_RECOGNIZED, EXPORT_FAILED }

/** Strokes selected on one page: with the lasso, or whole words with a long press ([words] then set). */
data class Selection(val pageId: PageId, val strokeIds: Set<StrokeId>, val bounds: Bounds, val words: WordRange? = null)

/** Selected handwritten words [first]..[last] in the page's reading order, with each word's area (handles at the ends). */
data class WordRange(val first: Int, val last: Int, val areas: List<Bounds>)

/**
 * Editor state holder. Every change is applied in memory first (instant feedback) and then queued for storage
 * (autosave); the document survives rotation, closing the app and process death.
 */
@HiltViewModel(assistedFactory = EditorViewModel.Factory::class)
class EditorViewModel @AssistedInject constructor(
    @Assisted notebookKey: String,
    private val content: NotebookContentRepository,
    notebooks: NotebookRepository,
    private val penPreferences: PenPreferences,
    private val recognizer: HandwritingRecognizer,
    private val indexer: IndexScheduler,
    private val corrector: TextCorrector,
    private val settings: AppSettings,
    private val exporter: NotebookExporter,
    private val metrics: TextBoxMetrics,
) : ViewModel() {
    /** Strokes written since the last automatic conversion (one line at a time). */
    private val autoPending = LinkedHashMap<StrokeId, PageId>()
    private var autoJob: Job? = null
    private var previewJob: Job? = null
    /** The line converted last by automatic conversion: writing that continues it is read again together. */
    private var lastLine: ConvertedTail? = null
    /** Text boxes the eraser went over in this gesture, as they were before it. */
    private val erasedBoxes = LinkedHashMap<TextBoxId, TextBox>()
    private val profile = HandwritingProfile()
    /** One conversion at a time: each one may extend the paragraph the previous one created. */
    private val conversion = Mutex()
    private val notebookId = NotebookId(UUID.fromString(notebookKey))
    private val clock: () -> Long = System::currentTimeMillis
    private val history = UndoHistory()
    private var eraseSession: EraseSession? = null
    private var noticeCount = 0L
    private var correction: PendingCorrection? = null
    private var correctionJob: Job? = null
    /** The fixed end of a selection while one of its handles is dragged. */
    private var dragAnchor: Int? = null
    private var modelOffered = false
    private var wordCache:Pair<List<Stroke>, List<Pair<Int, List<Stroke>>>>? = null

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Viewport kept here so it survives configuration changes; written by the canvas view, never observed. */
    var camera: Camera = Camera()

    init {
        viewModelScope.launch {
            val loaded = content.load(notebookId)
            _state.update { it.copy(document = EditorDocument(loaded.pages, loaded.strokes, loaded.textBoxes), loading = false) }
            loaded.pages.filter { it.background == PageBackground.LINED }.forEach { snapToRuling(it.id) }
            profile.observe(loaded.strokes.values.flatten().filter { it.tool != ToolType.HIGHLIGHTER }.takeLast(PROFILE_SEED_STROKES))
            // Index pages written before the model was available (skipped quickly when already indexed).
            loaded.strokes.forEach { (pageId, strokes) -> indexer.schedule(pageId, strokes, delayMillis = INITIAL_INDEX_DELAY) }
        }
        viewModelScope.launch {
            recognizer.checkModel()
            recognizer.modelState.collect { model ->
                _state.update { it.copy(modelState = model, recognitionLanguage = recognizer.language) }
            }
        }
        viewModelScope.launch {
            settings.autoConvert.collect { enabled -> _state.update { it.copy(autoConvert = enabled, livePreview = it.livePreview.takeIf { enabled }) } }
        }
        viewModelScope.launch {
            settings.strikeToErase.collect { enabled -> _state.update { it.copy(scribbleToErase = enabled) } }
        }
        viewModelScope.launch {
            settings.paperTheme.collect { paper -> _state.update { it.copy(paper = paper) } }
        }
        viewModelScope.launch {
            settings.sideButton.collect { action -> _state.update { it.copy(sideButton = action) } }
        }
        viewModelScope.launch {
            settings.pressureCurve.collect { curve -> _state.update { it.copy(pressureCurve = curve) } }
        }
        viewModelScope.launch {
            settings.recentColors.collect { recent -> _state.update { it.copy(recentColors = recent) } }
        }
        viewModelScope.launch {
            settings.recognitionLanguage.collect { tag -> _state.update { it.copy(recognitionLanguage = tag) } }
        }
        viewModelScope.launch {
            penPreferences.load()?.let { setup -> _state.update { it.copy(tools = it.tools.restoredFrom(setup)) } }
        }
        viewModelScope.launch {
            notebooks.observeTitle(notebookId).collect { title -> _state.update { it.copy(title = title.orEmpty()) } }
        }
    }

    fun addStroke(stroke: Stroke) {
        val placed = stroke.copy(z = _state.value.document.nextZ(stroke.pageId))
        val edit = Edit(stroke.pageId, removed = emptyList(), added = listOf(placed))
        history.record(edit)
        applyAndSave(edit)
        appendPageIfLast(stroke.pageId)
        if (correctTyped(placed)) return
        if (_state.value.autoConvert && stroke.tool != ToolType.HIGHLIGHTER) scheduleAutoConvert(placed)
    }

    // --- Correcting typed text with the pen ---

    /**
     * Handwriting over typed words waits for a pause and then replaces them; a caret drawn between two words waits for
     * the handwriting to insert there. Returns true when [stroke] became (part of) such a correction.
     */
    private fun correctTyped(stroke: Stroke): Boolean {
        if (stroke.tool == ToolType.HIGHLIGHTER || _state.value.modelState != ModelState.Ready) return false
        val b = stroke.points.bounds()
        correction?.let { pending ->
            if (pending.pageId == stroke.pageId && pending.area.intersects(b)) {
                correction = pending.copy(strokeIds = pending.strokeIds + stroke.id, area = pending.area.union(b))
                scheduleCorrection(CORRECTION_PAUSE)
                return true
            }
            flushCorrection()
        }
        if (InkGestures.straightLine(stroke.points)) return false // underlines and strike-throughs stay ink
        val boxes = _state.value.document.textBoxesOf(stroke.pageId)
        InkGestures.caret(stroke.points)?.let { (x, bottom) ->
            val (box, insertion) = boxes.firstNotNullOfOrNull { box ->
                PenCorrection.caretAt(box.text, metrics.words(box), x, bottom)?.let { box to it }
            } ?: return@let
            Log.d(TAG, "pen correction: caret in '${box.text.take(30)}' at ${insertion.index}")
            correction = PendingCorrection(stroke.pageId, box.id, emptyList(), insertion.area, insertion, stroke.id, box.text)
            scheduleCorrection(CARET_WAIT)
            return true
        }
        val (box, under) = boxes.firstNotNullOfOrNull { box ->
            PenCorrection.wordsUnder(b, metrics.words(box)).takeIf { it.isNotEmpty() }?.let { box to it }
        } ?: return false
        Log.d(TAG, "pen correction: writing over ${under.map { it.word }}")
        correction = PendingCorrection(stroke.pageId, box.id, listOf(stroke.id), under.fold(b) { area, w -> area.union(w.bounds) })
        scheduleCorrection(CORRECTION_PAUSE)
        return true
    }

    /** The words of [box] the handwriting covers for the most part (a mark on the edge of a word does not count). */
    private fun coveredWords(strokes: List<Stroke>, box: TextBox) =
        SelectionGeometry.boundsOf(strokes).let { area -> PenCorrection.wordsUnder(area, metrics.words(box)).filter { InkGestures.covers(area, it.bounds) } }

    private fun scheduleCorrection(wait: Long) {
        correctionJob?.cancel()
        correctionJob = viewModelScope.launch {
            delay(wait)
            flushCorrection()
        }
    }

    private fun flushCorrection() {
        val pending = correction ?: return
        correction = null
        correctionJob?.cancel()
        viewModelScope.launch { conversion.withLock { applyCorrection(pending) } }
    }

    /** Reads the handwriting and puts it in the text, in one undoable edit; unreadable writing stays ink. */
    private suspend fun applyCorrection(pending: PendingCorrection) {
        val box = boxById(pending.boxId) ?: return
        val pageStrokes = _state.value.document.strokesOf(pending.pageId)
        val strokes = pageStrokes.filter { it.id in pending.strokeIds }
        if (strokes.isEmpty()) return // a caret with nothing written after it stays a drawing
        // The text changed meanwhile (erased, edited, undone): the caret no longer points where it was drawn.
        if (pending.insertion != null && box.text != pending.boxText) return
        val written = recognizeLines(pending.pageId, strokes).joinToString(" ") { it.text }.trim()
        // Ticks, arrows and signs written over text are notes, not words: they stay ink.
        if (Words.of(written).isEmpty()) return
        val text = pending.insertion?.let { PenCorrection.insert(box.text, it, written) }
            ?: PenCorrection.replace(box.text, coveredWords(strokes, box), written)
            ?: return
        Log.d(TAG, "pen correction: '${box.text}' -> '$text'")
        val caret = pageStrokes.filter { it.id == pending.caretId }
        val fixed = box.copy(text = text, doubts = box.doubtsStillIn(text))
        commitBoxEdit(Edit(pending.pageId, strokes + caret, emptyList(), textBoxesAdded = listOf(fixed), textBoxesRemoved = listOf(box)))
        learnWords(box.text, text)
    }

    private fun Bounds.union(other: Bounds) =
        Bounds(minOf(minX, other.minX), minOf(minY, other.minY), maxOf(maxX, other.maxX), maxOf(maxY, other.maxY))

    /**
     * A scribble over words or an area-eraser loop: the handwritten [strokeIds] and the typed [pieces] (characters
     * as shown, per box) go in one undoable edit, and a notice offers to undo it. The gesture itself is never drawn.
     */
    fun eraseWords(pageId: PageId, strokeIds: Set<StrokeId>, pieces: Map<TextBoxId, List<IntRange>>) {
        val doc = _state.value.document
        val strokes = doc.strokesOf(pageId).filter { it.id in strokeIds }
        val boxes = doc.textBoxesOf(pageId).filter { it.id in pieces }
        val updated = boxes.map { box ->
            val text = pieces.getValue(box.id).sortedByDescending { it.first }.fold(box.text) { t, shown -> Markdown.removeShown(t, shown) }
            box.copy(text = text, doubts = box.doubtsStillIn(text)).takeIf { text.isNotBlank() }
        }
        val edit = Edit(pageId, strokes, emptyList(), textBoxesAdded = updated.filterNotNull(), textBoxesRemoved = boxes)
        if (edit.isEmpty) return
        history.record(edit)
        applyAndSave(edit)
        val words = SelectionGeometry.wordsInReadingOrder(strokes).size + pieces.values.sumOf { it.size }
        Log.d(TAG, "scribble: erased $words word(s)")
        _state.update { it.copy(erased = ErasedNotice(words, ++noticeCount)) }
    }

    fun dismissErasedNotice() = _state.update { it.copy(erased = null) }

    /** "Undo" on the notice after a scribble. */
    fun undoErase() {
        dismissErasedNotice()
        undo()
    }

    // --- Word selection (long press, handles, moving) ---

    /** True when a long press at this page point would select a handwritten word. */
    fun hasWordAt(pageId: PageId, x: Float, y: Float): Boolean = wordIndexAt(pageId, x, y) >= 0

    /** Selects the handwritten word under a long-pressed point (pen held still or finger); false if there is none. */
    fun onLongPress(pageId: PageId, x: Float, y: Float): Boolean {
        val index = wordIndexAt(pageId, x, y)
        if (index < 0) return false
        dismissDoubt()
        selectWords(pageId, index, index)
        return true
    }

    /**
     * A selection handle (or the pen right after a long press) dragged to a page point: the selection runs from the
     * fixed end to the word nearest the point, across lines.
     */
    fun dragSelectionHandle(start: Boolean, x: Float, y: Float) {
        val selection = _state.value.selection ?: return
        if (selection.words == null) return
        // Positions are found again in the page as it is now: undo or a conversion may have changed its words.
        val words = pageWords(selection.pageId)
        val selected = words.indices.filter { i -> words[i].second.any { it.id in selection.strokeIds } }
        if (selected.isEmpty()) return clearSelection()
        val anchor = (dragAnchor ?: if (start) selected.last() else selected.first()).coerceIn(words.indices).also { dragAnchor = it }
        val index = nearestWord(selection.pageId, x, y).takeIf { it >= 0 } ?: return
        selectWords(selection.pageId, minOf(anchor, index), maxOf(anchor, index))
    }

    fun endHandleDrag() {
        dragAnchor = null
    }

    /** Moves the selected strokes by ([dx], [dy]) page units: new strokes in place of the old ones, one undoable edit. */
    fun moveSelection(dx: Float, dy: Float) {
        val selection = _state.value.selection ?: return
        val old = _state.value.document.strokesOf(selection.pageId).filter { it.id in selection.strokeIds }
        if (old.isEmpty()) return
        val moved = old.map { it.copy(id = StrokeId.new(), points = it.points.translated(dx, dy), createdAtMillis = clock()) }
        val edit = Edit(selection.pageId, old, moved)
        history.record(edit)
        applyAndSave(edit)
        val b = selection.bounds
        _state.update { it.copy(selection = Selection(selection.pageId, moved.mapTo(HashSet()) { s -> s.id }, Bounds(b.minX + dx, b.minY + dy, b.maxX + dx, b.maxY + dy))) }
    }

    private fun selectWords(pageId: PageId, first: Int, last: Int) {
        val words = pageWords(pageId).subList(first, last + 1).map { it.second }
        val strokes = words.flatten()
        val range = WordRange(first, last, words.map(SelectionGeometry::boundsOf))
        _state.update { it.copy(selection = Selection(pageId, strokes.mapTo(HashSet()) { s -> s.id }, SelectionGeometry.boundsOf(strokes), range)) }
    }

    private fun wordIndexAt(pageId: PageId, x: Float, y: Float): Int = pageWords(pageId).indexOfFirst { (_, word) ->
        SelectionGeometry.boundsOf(word).inflate(LONG_PRESS_SLOP).let { b -> x in b.minX..b.maxX && y in b.minY..b.maxY }
    }

    /** The word nearest a point: on the line closest to it vertically, then the closest along that line. */
    private fun nearestWord(pageId: PageId, x: Float, y: Float): Int {
        val words = pageWords(pageId)
        if (words.isEmpty()) return -1
        fun distance(from: Float, to: Float, value: Float) = if (value < from) from - value else if (value > to) value - to else 0f
        val lineBounds = words.groupBy({ it.first }, { SelectionGeometry.boundsOf(it.second) })
        val line = lineBounds.minBy { (_, b) -> distance(b.minOf { it.minY }, b.maxOf { it.maxY }, y) }.key
        return words.indices.filter { words[it].first == line }
            .minBy { SelectionGeometry.boundsOf(words[it].second).let { b -> distance(b.minX, b.maxX, x) } }
    }

    /** Handwritten words of a page in reading order, each with its line number; kept while the page is unchanged. */
    private fun pageWords(pageId: PageId): List<Pair<Int, List<Stroke>>> {
        val strokes = _state.value.document.strokesOf(pageId)
        wordCache?.takeIf { it.first === strokes }?.let { return it.second }
        val words = SelectionGeometry.groupIntoLines(strokes.filter { it.tool != ToolType.HIGHLIGHTER })
            .flatMapIndexed { line, lineStrokes -> SelectionGeometry.groupIntoWords(lineStrokes).map { line to it } }
        wordCache = strokes to words
        return words
    }

    private fun StrokePoints.translated(dx: Float, dy: Float) =
        StrokePoints(FloatArray(size) { xs[it] + dx }, FloatArray(size) { ys[it] + dy }, timesMillis, pressures, tilts, orientations)

    private fun boxBounds(box: TextBox): Bounds =
        Bounds(box.x, box.y, box.x + metrics.textWidth(box), box.y + metrics.height(box))

    // --- Automatic conversion (handwriting → text a moment after the pen stops) ---

    /** Writing with auto-convert on but no model (e.g. a fresh install): offer the download, once per editor visit. */
    private fun offerModelOnce() {
        if (modelOffered || _state.value.modelState != ModelState.Absent) return
        modelOffered = true
        _state.update { it.copy(askModelDownload = true) }
    }

    fun setAutoConvert(enabled: Boolean) {
        settings.setAutoConvert(enabled)
        if (enabled && _state.value.modelState != ModelState.Ready) _state.update { it.copy(askModelDownload = true) }
    }

    /**
     * Converts whole lines, so the recognizer sees each line in context: a line is converted when the pen moves
     * on to another line (or page), or after a pause longer than a thinking break.
     */
    private fun scheduleAutoConvert(stroke: Stroke) {
        if (_state.value.modelState != ModelState.Ready) {
            offerModelOnce()
            return
        }
        if (startsAnotherLine(stroke)) {
            Log.d(TAG, "auto: stroke starts another line -> convert pending (${autoPending.size} strokes)")
            flushAutoConvert()
        }
        autoPending[stroke.id] = stroke.pageId
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            delay(AUTO_CONVERT_DELAY)
            Log.d(TAG, "auto: pause ${AUTO_CONVERT_DELAY} ms -> convert pending (${autoPending.size} strokes)")
            flushAutoConvert()
        }
        schedulePreview(stroke.pageId)
    }

    /**
     * Reads the line being written right after each stroke (dictionary only, no AI: tens of ms), so the user sees
     * at once whether the writing is understood. A newer stroke cancels the previous reading.
     */
    private fun schedulePreview(pageId: PageId) {
        previewJob?.cancel()
        val ids = autoPending.keys.toSet()
        previewJob = viewModelScope.launch {
            delay(PREVIEW_DELAY)
            val pageStrokes = _state.value.document.strokesOf(pageId).filter { it.tool != ToolType.HIGHLIGHTER }
            val strokes = writingOnly(pageStrokes.filter { it.id in ids }, pageStrokes)
            if (strokes.isEmpty()) return@launch
            val bounds = SelectionGeometry.boundsOf(strokes)
            val context = textBefore(pageId, bounds)
            val text = corrector.read(recognizer.candidates(strokes, preContext = context), recognizer.language, context, useAi = false)
                ?.text?.trim().orEmpty()
            _state.update { it.copy(livePreview = text.takeIf(String::isNotEmpty)?.let { t -> LivePreview(pageId, bounds, t) }) }
        }
    }

    private fun startsAnotherLine(stroke: Stroke): Boolean {
        val pageId = autoPending.values.firstOrNull() ?: return false
        if (pageId != stroke.pageId) return true
        val pending = _state.value.document.strokesOf(pageId).filter { it.id in autoPending }
        val b = stroke.points.bounds()
        // Accents, "i" dots and "t" bars are added after the word: they finish the line, never start another one.
        if (SelectionGeometry.isMark(b, SelectionGeometry.typicalHeight(pending))) return false
        // The line being written: accents and dashes grouped on their own do not count as a line.
        val line = SelectionGeometry.groupIntoLines(pending).lastOrNull(profile::isWriting) ?: return false
        val current = SelectionGeometry.boundsOf(line)
        // Clearly on the next line (a descender or a slightly lower word is still the same line), or above it.
        val lineHeight = SelectionGeometry.typicalHeight(line)
        return b.minY > current.maxY - lineHeight * SAME_LINE_OVERLAP || b.maxY < current.minY
    }

    /**
     * What automatic conversion turns into text: no drawings, and no line made only of marks (a dash, a dot, a
     * lone accent), which would become a stray "t" or "I". Those stay ink.
     */
    private fun writingOnly(strokes: List<Stroke>, pageStrokes: List<Stroke>): List<Stroke> {
        val text = DrawingFilter.split(strokes, pageStrokes, profile.usualHeight()).text
        return SelectionGeometry.groupIntoLines(text).filter(profile::isWriting).flatten()
    }

    /** Converts what is pending in its own job, so a new stroke never cancels a conversion halfway. */
    private fun flushAutoConvert() {
        autoJob?.cancel()
        previewJob?.cancel()
        _state.update { it.copy(livePreview = null) }
        val batch = autoPending.entries.groupBy({ it.value }, { it.key })
        autoPending.clear()
        batch.forEach { (pageId, ids) ->
            viewModelScope.launch { conversion.withLock { convertStrokes(pageId, ids.toSet(), keepDrawings = true) } }
        }
    }

    /**
     * Recognizes [ids] line by line and places the text; false when nothing was recognized. Automatic conversion
     * [keepDrawings]: shapes and the writing inside/next to them stay ink (a lasso conversion converts everything).
     */
    private suspend fun convertStrokes(pageId: PageId, ids: Set<StrokeId>, keepDrawings: Boolean = false): Boolean {
        val pageStrokes = _state.value.document.strokesOf(pageId).filter { it.tool != ToolType.HIGHLIGHTER }
        val selected = pageStrokes.filter { it.id in ids }
        val strokes = if (keepDrawings) writingOnly(selected, pageStrokes) else selected
        Log.d(TAG, "convert: selected=${selected.size} kept as text=${strokes.size} usualLineHeight=${profile.usualHeight()}")
        if (strokes.isEmpty()) return false
        if (keepDrawings && rereadLine(pageId, strokes)) return true
        val lines = recognizeLines(pageId, strokes)
        Log.d(TAG, "convert: ${lines.size} line(s): " + lines.joinToString { "'${it.text}' ${it.style} h=${(it.bounds.maxY - it.bounds.minY).toInt()}" })
        if (lines.isEmpty()) return false
        val box = placeText(pageId, strokes, lines)
        lastLine = if (keepDrawings) lines.last().let { line ->
            val lineStrokes = strokes.filter { SelectionGeometry.boundsOf(listOf(it)).let { b -> b.minY < line.bounds.maxY && b.maxY > line.bounds.minY } }
            ConvertedTail(pageId, box, box.text.length - TextPlacement.markdownOf(line).length, lineStrokes, line.bounds)
        } else null
        reviewLater(box)
        return true
    }

    /**
     * Writing that continues the line converted last (after a pause in the middle of a word or sentence): the
     * whole line is read again, old handwriting and new together, and its text replaced. So "c" + "or" + "rettore"
     * becomes "correttore" instead of three fragments. Only while that text is untouched since.
     */
    private suspend fun rereadLine(pageId: PageId, strokes: List<Stroke>): Boolean {
        val tail = lastLine?.takeIf { it.pageId == pageId && boxById(it.box.id) == it.box } ?: return false
        val bounds = SelectionGeometry.boundsOf(strokes)
        val lineHeight = tail.bounds.maxY - tail.bounds.minY
        val overlap = minOf(bounds.maxY, tail.bounds.maxY) - maxOf(bounds.minY, tail.bounds.minY)
        val sameLine = overlap >= minOf(lineHeight, bounds.maxY - bounds.minY) * SAME_LINE_SHARE && bounds.minX >= tail.bounds.minX
        if (!sameLine || SelectionGeometry.groupIntoLines(strokes).size != 1) return false
        val all = tail.strokes + strokes
        val prefix = tail.box.text.substring(0, tail.textStart)
        val line = recognizeLines(pageId, all, context = Markdown.plain(prefix).takeLast(PRE_CONTEXT_CHARS)).singleOrNull() ?: return false
        // In the middle of a paragraph the line is plain text: a heading or bullet marker there would show as "##".
        val midParagraph = prefix.isNotEmpty() && !prefix.endsWith('\n')
        val markdown = if (midParagraph) line.text.trim() else TextPlacement.markdownOf(line)
        val text = prefix + markdown
        Log.d(TAG, "reread line: '${tail.box.text.substring(tail.textStart)}' + ${strokes.size} strokes -> '$markdown'")
        val box = tail.box.copy(
            text = text,
            width = maxOf(tail.box.width, bounds.maxX - tail.box.x),
            doubts = tail.box.doubtsStillIn(prefix) + line.doubts,
            sourceStrokeIds = if (tail.box.sourceStrokeIds.isEmpty()) emptyList() else tail.box.sourceStrokeIds + strokes.map { it.id },
        )
        val edit = Edit(pageId, strokes, emptyList(), textBoxesAdded = listOf(box), textBoxesRemoved = listOf(tail.box))
        history.record(edit)
        applyAndSave(edit)
        lastLine = tail.copy(box = box, strokes = all, bounds = SelectionGeometry.boundsOf(all))
        reviewLater(box)
        return true
    }

    /**
     * The optional local AI rereads the page and settles the paragraph's doubtful words (in the background, so
     * writing never waits): a word it confirms loses its underline, a word it changes keeps one, with the original
     * reading offered back. Skipped if the paragraph changed meanwhile.
     */
    private fun reviewLater(box: TextBox) {
        if (box.doubts.values.none { it.isNotEmpty() }) return
        viewModelScope.launch {
            val picks = corrector.review(pageText(box.pageId), Markdown.plain(box.text), box.doubts, recognizer.language)
            if (picks.isEmpty()) return@launch
            val current = boxById(box.id)?.takeIf { it == box } ?: return@launch
            var text = current.text
            val doubts = current.doubts.toMutableMap()
            picks.forEach { (word, pick) ->
                doubts.remove(word)
                if (pick != word) {
                    text = Words.replace(text, word, 0, pick)
                    if (Words.of(pick).size == 1) doubts[pick] = listOf(word)
                }
            }
            Log.d(TAG, "review: $picks -> '$text'")
            replaceBox(current, current.copy(text = text, doubts = doubts))
        }
    }

    /** Everything typed on the page, top to bottom: what the page is about, for the AI. */
    private fun pageText(pageId: PageId): String =
        _state.value.document.textBoxesOf(pageId).sortedBy { it.y }.joinToString("\n") { Markdown.plain(it.text) }

    private suspend fun recognizeLines(pageId: PageId, strokes: List<Stroke>, context: String? = null): List<ConvertedLine> {
        val groups = SelectionGeometry.groupIntoLines(strokes)
        var context = context ?: textBefore(pageId, SelectionGeometry.boundsOf(groups.first()))
        return groups.mapNotNull { line ->
            val candidates = recognizer.candidates(line, preContext = context)
            val reading = corrector.read(candidates, recognizer.language, "${pageText(pageId)}\n$context".trim().takeLast(AI_CONTEXT_CHARS))
            val text = reading?.text?.trim().orEmpty()
            Log.d(TAG, "line: ${line.size} strokes candidates=${candidates.size} chosen='$text'")
            if (text.isEmpty()) return@mapNotNull null
            context = "$context $text".takeLast(PRE_CONTEXT_CHARS)
            ConvertedLine(text, SelectionGeometry.boundsOf(line), profile.classify(line), reading?.doubts.orEmpty())
        }
    }

    /** Typed text just above [bounds] on the page: the recognizer's context for the first line. */
    private fun textBefore(pageId: PageId, bounds: Bounds): String =
        _state.value.document.textBoxesOf(pageId)
            .filter { it.y <= bounds.minY }
            .maxByOrNull { it.y }
            ?.let { Markdown.plain(it.text).takeLast(PRE_CONTEXT_CHARS) }
            .orEmpty()

    /**
     * Replaces the handwriting with markdown text in one undoable step: appended to the paragraph it continues,
     * or as a new paragraph where it was written, always at the body size (headings scale from it).
     */
    private fun placeText(pageId: PageId, strokes: List<Stroke>, lines: List<ConvertedLine>): TextBox {
        val markdown = TextPlacement.join(lines)
        val bounds = SelectionGeometry.boundsOf(strokes)
        val boxes = _state.value.document.textBoxesOf(pageId)
        val continuation = TextPlacement.continuation(boxes, lines.first(), TextPlacement.markdownOf(lines.first()), metrics::height)
        val doubts = lines.fold(emptyMap<String, List<String>>()) { all, line -> all + line.doubts }
        val sources = strokes.map { it.id }
        val (removedBox, addedBox) = if (continuation != null) {
            val box = continuation.box
            box to box.copy(
                text = box.text + continuation.separator + markdown,
                width = maxOf(box.width, bounds.maxX - box.x),
                doubts = box.doubts + doubts,
                // A paragraph without known handwriting (older versions) cannot be brought back as a whole.
                sourceStrokeIds = if (box.sourceStrokeIds.isEmpty()) emptyList() else box.sourceStrokeIds + sources,
            )
        } else {
            null to TextBox(
                id = TextBoxId.new(),
                pageId = pageId,
                x = bounds.minX,
                y = textTop(pageId, lines.first()),
                width = (bounds.maxX - bounds.minX).coerceAtLeast(MIN_TEXT_WIDTH),
                text = markdown,
                doubts = doubts,
                sourceStrokeIds = sources,
            )
        }
        Log.d(TAG, "place: " + (continuation?.let { "append to '${it.box.text.takeLast(30)}' with '${it.separator}'" } ?: "new box") + " -> '${addedBox.text}'")
        val edit = Edit(pageId, strokes, emptyList(), textBoxesAdded = listOf(addedBox), textBoxesRemoved = listOfNotNull(removedBox))
        history.record(edit)
        applyAndSave(edit)
        return addedBox
    }

    fun beginErase(pageId: PageId) {
        eraseSession = EraseSession(pageId, _state.value.tools.eraserMode, clock)
        erasedBoxes.clear()
    }

    /**
     * The eraser went over a piece of the text (a word, a number, a sign): only that piece disappears, at once, as
     * part of the same undoable gesture. [shown] = its characters in the text as it is shown now.
     */
    fun erasePiece(id: TextBoxId, shown: IntRange) {
        val session = eraseSession ?: return
        val box = _state.value.document.textBoxesOf(session.pageId).firstOrNull { it.id == id } ?: return
        erasedBoxes.getOrPut(id) { box }
        val text = Markdown.removeShown(box.text, shown)
        _state.update {
            it.copy(document = if (text.isBlank()) it.document.withoutTextBox(box) else it.document.withTextBox(box.copy(text = text, doubts = box.doubtsStillIn(text))))
        }
    }

    /** Erases on the gesture's page with [circle] in page coordinates (in memory; stored at the end of the gesture). */
    fun eraseAt(circle: EraserCircle) {
        val session = eraseSession ?: return
        val strokes = _state.value.document.strokesOf(session.pageId)
        session.eraseAt(strokes, circle)?.let { edit -> _state.update { it.copy(document = it.document.apply(edit)) } }
    }

    fun endErase() {
        val session = eraseSession ?: return
        eraseSession = null
        val boxes = _state.value.document.textBoxesOf(session.pageId)
        val edit = session.toEdit(_state.value.document.strokesOf(session.pageId)).copy(
            textBoxesRemoved = erasedBoxes.values.toList(),
            textBoxesAdded = erasedBoxes.keys.mapNotNull { id -> boxes.firstOrNull { it.id == id } },
        )
        erasedBoxes.clear()
        if (edit.isEmpty) return // nothing erased: keep undo on the page last edited
        history.record(edit)
        content.saveStrokeEdit(edit.pageId, edit.removed, edit.added)
        edit.textBoxesRemoved.forEach { removed -> if (edit.textBoxesAdded.none { it.id == removed.id }) content.deleteTextBox(removed.id) }
        edit.textBoxesAdded.forEach { content.saveTextBox(it) }
        refreshHistory(edit.pageId)
        indexer.schedule(edit.pageId, _state.value.document.strokesOf(edit.pageId))
    }

    fun undo() = replay(history::undo)

    fun redo() = replay(history::redo)

    fun selectTool(tool: EditorTool) = updateTools { it.select(tool) }

    /** The pen's double tap, as set in the settings: eraser or lasso and back, or undo. */
    fun onPenDoubleTap() = when (settings.doubleTap.value) {
        DoubleTapAction.ERASER -> toggleTool(EditorTool.Eraser)
        DoubleTapAction.LASSO -> toggleTool(EditorTool.Lasso)
        DoubleTapAction.UNDO -> undo()
        DoubleTapAction.NONE -> Unit
    }

    /** [tool] ↔ the last drawing tool. */
    private fun toggleTool(tool: EditorTool) = updateTools { tools ->
        tools.select(if (tools.tool == tool) EditorTool.Draw(tools.drawType) else tool)
    }

    fun selectColor(type: ToolType, argb: Int) = updateTools { it.withColor(type, argb) }

    /** A color from the free picker: used now and kept among the recent ones (stored opaque). */
    fun pickCustomColor(type: ToolType, argb: Int) {
        selectColor(type, argb)
        settings.addRecentColor(argb or 0xFF000000.toInt())
    }

    fun selectSize(type: ToolType, index: Int) = updateTools { it.withSizeIndex(type, index) }

    fun selectEraserMode(mode: EraserMode) = updateTools { it.copy(eraserMode = mode) }

    fun setToolbarCollapsed(collapsed: Boolean) = _state.update { it.copy(toolbarCollapsed = collapsed) }

    fun setBackground(pageIndex: Int, background: PageBackground) {
        val page = _state.value.document.pages.getOrNull(pageIndex)?.copy(background = background) ?: return
        _state.update { it.copy(document = it.document.withPage(page)) }
        content.setBackground(page)
        if (background == PageBackground.LINED) snapToRuling(page.id)
    }

    /**
     * Top of a new paragraph for its first handwritten [line]: on lined paper its baseline goes on the ruled line
     * nearest the handwriting's baseline, elsewhere it starts where the handwriting starts.
     */
    private fun textTop(pageId: PageId, line: ConvertedLine): Float {
        val page = _state.value.document.pages.firstOrNull { it.id == pageId }
        if (page?.background != PageBackground.LINED) return line.bounds.minY
        val baseline = line.bounds.maxY - (line.bounds.maxY - line.bounds.minY) * DESCENDER_SHARE
        return Ruling.boxTopFor(baseline, TextBox.DEFAULT_FONT_SIZE, Ruling.rowsOf(TextPlacement.markdownOf(line)))
    }

    /** Text placed before the ruling was followed (or on a page just made lined) moves onto the ruled lines. */
    private fun snapToRuling(pageId: PageId) {
        val moved = _state.value.document.textBoxesOf(pageId).map { it to Ruling.snapped(it) }.filter { (old, new) -> old != new }
        if (moved.isEmpty()) return
        _state.update { state -> state.copy(document = moved.fold(state.document) { doc, (_, box) -> doc.withTextBox(box) }) }
        moved.forEach { (_, box) -> content.saveTextBox(box) }
    }

    /** Inserts a blank page after [pageIndex], with the same paper. */
    fun addPageAfter(pageIndex: Int) {
        val pages = _state.value.document.pages
        val after = pages.getOrNull(pageIndex) ?: return
        val page = Page(PageId.new(), after.background)
        _state.update { it.copy(document = it.document.copy(pages = pages.toMutableList().apply { add(pageIndex + 1, page) })) }
        content.addPage(notebookId, page, after.id)
    }

    /** Moves the page to the trash (kept in the database); the last remaining page cannot be deleted. */
    fun deletePage(pageIndex: Int) {
        val pages = _state.value.document.pages
        if (pages.size <= 1) return
        val page = pages.getOrNull(pageIndex) ?: return
        _state.update { it.copy(document = it.document.copy(pages = pages - page)) }
        content.deletePage(page.id)
    }

    fun movePage(pageIndex: Int, delta: Int) {
        val pages = _state.value.document.pages.toMutableList()
        val target = pageIndex + delta
        if (pageIndex !in pages.indices || target !in pages.indices) return
        val page = pages.removeAt(pageIndex)
        pages.add(target, page)
        _state.update { it.copy(document = it.document.copy(pages = pages)) }
        content.movePage(page.id, pages.getOrNull(target - 1)?.id, pages.getOrNull(target + 1)?.id)
    }

    // --- Lasso selection and conversion to text ---

    fun onLasso(pageId: PageId, polygon: FloatArray) {
        val selected = _state.value.document.strokesOf(pageId).filter { SelectionGeometry.selects(polygon, it) }
        val selection = selected.takeIf { it.isNotEmpty() }?.let { strokes ->
            Selection(pageId, strokes.mapTo(HashSet()) { it.id }, SelectionGeometry.boundsOf(strokes))
        }
        _state.update { it.copy(selection = selection) }
    }

    fun clearSelection() = _state.update { it.copy(selection = null) }

    /** A finger tap on empty paper: closes text editing (saving it) and clears the selection. */
    fun onEmptyTap() {
        dismissDoubt()
        finishTextEditing()
        clearSelection()
    }

    /** Deletes the selected strokes (undoable). */
    fun deleteSelection() {
        val selection = _state.value.selection ?: return
        val removed = _state.value.document.strokesOf(selection.pageId).filter { it.id in selection.strokeIds }
        val edit = Edit(selection.pageId, removed, emptyList())
        history.record(edit)
        applyAndSave(edit)
        clearSelection()
    }

    /** Recognizes the selection; asks for the model download first if needed. */
    fun convertSelection() {
        val selection = _state.value.selection ?: return
        when (_state.value.modelState) {
            ModelState.Ready -> recognize(selection)
            ModelState.Downloading -> Unit
            else -> _state.update { it.copy(askModelDownload = true) }
        }
    }

    /** From the model indicator: offer the download (or convert if a selection is waiting). */
    fun convertSelectionOrAskModel() {
        if (_state.value.selection != null) convertSelection() else _state.update { it.copy(askModelDownload = true) }
    }

    fun confirmModelDownload() {
        _state.update { it.copy(askModelDownload = false) }
        viewModelScope.launch {
            recognizer.downloadModel()
            if (recognizer.modelState.value == ModelState.Ready) {
                _state.value.selection?.let { recognize(it) }
                _state.value.document.strokes.forEach { (pageId, strokes) -> indexer.schedule(pageId, strokes) }
            }
        }
    }

    fun dismissModelDownload() = _state.update { it.copy(askModelDownload = false) }

    // --- Text boxes ---

    fun onTextBoxTapped(id: TextBoxId) {
        val box = boxById(id) ?: return
        _state.update { it.copy(editingTextBox = box, textDraft = box.text, textSelection = null, doubt = null) }
    }

    fun onTextDraftChange(text: String) = _state.update { it.copy(textDraft = text) }

    /** Ends in-place editing (Done, tap elsewhere, scroll); one undoable edit, an empty text deletes the box. */
    fun finishTextEditing() {
        val old = _state.value.editingTextBox ?: return
        val text = _state.value.textDraft
        _state.update { it.copy(editingTextBox = null) }
        val trimmed = text.trim()
        if (trimmed == old.text) return
        learnWords(old.text, trimmed)
        if (trimmed.isEmpty()) {
            commitBoxEdit(Edit(old.pageId, emptyList(), emptyList(), textBoxesRemoved = listOf(old)))
        } else {
            replaceBox(old, old.copy(text = trimmed, doubts = old.doubtsStillIn(trimmed)))
        }
    }

    /**
     * Words the user added or corrected by hand (e.g. "Fabro" → "Fabio") enrich the personal dictionary; when the
     * number of words is unchanged, each replaced word is remembered as a correction too.
     */
    private fun learnWords(before: String, after: String) {
        val oldWords = Words.of(before)
        val newWords = Words.of(after)
        val added = newWords.filterNot { it in oldWords.toSet() }
        val corrections = if (oldWords.size == newWords.size) oldWords.zip(newWords).filter { (a, b) -> a != b } else emptyList()
        if (added.isEmpty() && corrections.isEmpty()) return
        viewModelScope.launch {
            corrector.learn(added, recognizer.language)
            corrections.forEach { (wrong, right) -> corrector.learnCorrection(wrong, right, recognizer.language) }
        }
    }

    private fun replaceBox(old: TextBox, new: TextBox) =
        commitBoxEdit(Edit(old.pageId, emptyList(), emptyList(), textBoxesAdded = listOf(new), textBoxesRemoved = listOf(old)))

    // --- Doubtful words (inline correction) ---

    /**
     * A tap on a word (or a circle around it): its menu, with the readings kept at conversion first and then the
     * dictionary's suggestions, which arrive a moment later. [occurrence] counts that word in the box.
     */
    fun onWordTapped(id: TextBoxId, word: String, occurrence: Int) {
        finishTextEditing()
        val box = boxById(id) ?: return
        val stored = box.doubts[word]
        val menu = DoubtMenu(id, word, occurrence, stored.orEmpty(), box.sourceStrokeIds.isNotEmpty(), doubtful = stored != null)
        _state.update { it.copy(doubt = menu) }
        viewModelScope.launch {
            val suggestions = corrector.suggest(word, recognizer.language)
            _state.update { state ->
                val open = state.doubt?.takeIf { it == menu } ?: return@update state
                state.copy(doubt = open.copy(alternatives = (open.alternatives + suggestions).distinct().filter { it != word }.take(MAX_SUGGESTIONS)))
            }
        }
    }

    /** "Edit" in a word's menu: the text opens in place with that word selected. */
    fun editWord() {
        val menu = _state.value.doubt ?: return
        val box = boxById(menu.boxId) ?: return dismissDoubt()
        val range = Words.rangesOf(box.text, menu.word).getOrNull(menu.occurrence)
        _state.update { it.copy(doubt = null, editingTextBox = box, textDraft = box.text, textSelection = range) }
    }

    fun dismissDoubt() = _state.update { it.copy(doubt = null) }

    /** Replaces the tapped word with [alternative] (undoable) and remembers the correction. */
    fun chooseAlternative(alternative: String) {
        val menu = _state.value.doubt ?: return
        val box = boxById(menu.boxId) ?: return dismissDoubt()
        dismissDoubt()
        val text = Words.replace(box.text, menu.word, menu.occurrence, alternative)
        replaceBox(box, box.copy(text = text, doubts = box.doubts - menu.word))
        viewModelScope.launch { corrector.learnCorrection(menu.word, alternative, recognizer.language) }
    }

    /** The tapped word is right: no more underline, and an unusual word (a name) becomes a personal word. */
    fun keepDoubtWord() {
        val menu = _state.value.doubt ?: return
        val box = boxById(menu.boxId) ?: return dismissDoubt()
        dismissDoubt()
        replaceBox(box, box.copy(doubts = box.doubts - menu.word))
        viewModelScope.launch { corrector.learn(listOf(menu.word), recognizer.language) }
    }

    /** Brings back the handwriting the paragraph was converted from, in place of the text (undoable). */
    fun restoreHandwriting() {
        val menu = _state.value.doubt ?: return
        val box = boxById(menu.boxId) ?: return dismissDoubt()
        dismissDoubt()
        viewModelScope.launch {
            val alive = _state.value.document.strokesOf(box.pageId).mapTo(HashSet()) { it.id }
            val strokes = content.strokes(box.sourceStrokeIds).filter { it.id !in alive && it.pageId == box.pageId }
            if (strokes.isEmpty()) return@launch
            commitBoxEdit(Edit(box.pageId, emptyList(), strokes, textBoxesRemoved = listOf(box)))
        }
    }

    private fun boxById(id: TextBoxId): TextBox? = _state.value.document.textBoxes.values.flatten().firstOrNull { it.id == id }

    fun deleteTextBox() {
        val box = _state.value.editingTextBox ?: return
        _state.update { it.copy(editingTextBox = null) }
        commitBoxEdit(Edit(box.pageId, emptyList(), emptyList(), textBoxesRemoved = listOf(box)))
    }

    private fun commitBoxEdit(edit: Edit) {
        history.record(edit)
        applyAndSave(edit)
    }


    private fun recognize(selection: Selection) {
        _state.update { it.copy(recognizing = true) }
        viewModelScope.launch {
            val converted = conversion.withLock { convertStrokes(selection.pageId, selection.strokeIds) }
            _state.update { it.copy(recognizing = false) }
            if (converted) clearSelection() else _state.update { it.copy(message = EditorMessage.NOTHING_RECOGNIZED) }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    // --- Export ---

    fun export(kind: ExportKind, pageIndex: Int) {
        viewModelScope.launch {
            val request = runCatching {
                when (kind) {
                    ExportKind.PAGE_PDF -> {
                        val page = _state.value.document.pages.getOrNull(pageIndex) ?: return@launch
                        ShareRequest(exporter.exportPdf(notebookId, listOf(page.id)).path, MIME_PDF)
                    }
                    ExportKind.NOTEBOOK_PDF -> ShareRequest(exporter.exportPdf(notebookId).path, MIME_PDF)
                    ExportKind.TEXT -> ShareRequest(exporter.exportText(notebookId).path, MIME_TEXT)
                }
            }.getOrNull()
            _state.update { if (request == null) it.copy(message = EditorMessage.EXPORT_FAILED) else it.copy(share = request) }
        }
    }

    fun shareIntent(request: ShareRequest): Intent = exporter.shareIntent(File(request.path), request.mimeType)

    fun shareStarted() = _state.update { it.copy(share = null) }

    /** Changes the pen setup and remembers it for the next time the editor opens. */
    private fun updateTools(transform: (ToolState) -> ToolState) {
        _state.update { it.copy(tools = transform(it.tools)) }
        val setup = _state.value.tools.toPenSetup()
        viewModelScope.launch { penPreferences.save(setup) }
    }

    private fun replay(next: (PageId) -> Edit?) {
        val pageId = _state.value.activePageId ?: return
        val edit = next(pageId) ?: return
        applyAndSave(edit)
        // A selection whose strokes undo or redo took away is gone.
        val selection = _state.value.selection ?: return
        val alive = _state.value.document.strokesOf(selection.pageId).mapTo(HashSet()) { it.id }
        if (!alive.containsAll(selection.strokeIds)) clearSelection()
    }

    private fun applyAndSave(edit: Edit) {
        _state.update { it.copy(document = it.document.apply(edit)) }
        content.saveStrokeEdit(edit.pageId, edit.removed, edit.added)
        edit.textBoxesRemoved.forEach { content.deleteTextBox(it.id) }
        edit.textBoxesAdded.forEach { content.saveTextBox(it) }
        refreshHistory(edit.pageId)
        indexer.schedule(edit.pageId, _state.value.document.strokesOf(edit.pageId))
    }

    /** Writing on the last page appends a new blank page with the same paper. */
    private fun appendPageIfLast(pageId: PageId) {
        val pages = _state.value.document.pages
        if (pages.lastOrNull()?.id == pageId) addPageAfter(pages.lastIndex)
    }

    private fun refreshHistory(pageId: PageId) = _state.update {
        it.copy(activePageId = pageId, canUndo = history.canUndo(pageId), canRedo = history.canRedo(pageId))
    }

    private companion object {
        const val INITIAL_INDEX_DELAY = 10_000L
        const val MIN_TEXT_WIDTH = 240f
        /** Pause before a line is converted: long enough to think mid-sentence (the live reading shows at once). */
        const val AUTO_CONVERT_DELAY = 4_000L
        /** A stroke whose top is this far (in line heights) above the current line's bottom is on the same line. */
        const val SAME_LINE_OVERLAP = 0.3f
        /** Share of the shorter height two pieces of writing must share vertically to be one line. */
        const val SAME_LINE_SHARE = 0.5f
        const val MAX_SUGGESTIONS = 4
        /** Short wait after a stroke so a quick "i" dot or accent does not trigger a reading of its own. */
        const val PREVIEW_DELAY = 150L
        const val PRE_CONTEXT_CHARS = 40
        /** Page text the local AI sees when it corrects a line (the topic, not just the previous words). */
        const val AI_CONTEXT_CHARS = 600
        const val TAG = "TrattoConvert"
        const val PROFILE_SEED_STROKES = 400
        const val MIME_PDF = "application/pdf"
        const val MIME_TEXT = "text/plain"
        const val LONG_PRESS_SLOP = 12f
        /** Share of a handwritten line's height below its baseline (descenders). */
        const val DESCENDER_SHARE = 0.2f
        /** Pause after writing over typed words before it replaces them. */
        const val CORRECTION_PAUSE = 1_500L
        /** How long a caret waits for the words to insert. */
        const val CARET_WAIT = 6_000L
    }

    @AssistedFactory
    interface Factory {
        fun create(notebookKey: String): EditorViewModel
    }
}
