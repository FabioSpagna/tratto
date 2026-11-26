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
import it.tratto.notes.core.data.PenPreferences
import it.tratto.notes.core.inkcodec.EraserCircle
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
import it.tratto.notes.core.model.Stroke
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
import it.tratto.notes.core.export.PlacedWord
import it.tratto.notes.core.export.TextBoxMetrics
import it.tratto.notes.core.model.Markdown
import it.tratto.notes.feature.editor.text.ConvertedLine
import it.tratto.notes.feature.editor.text.DrawingFilter
import it.tratto.notes.feature.editor.text.HandwritingProfile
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
    val strikeToErase: Boolean = true,
    /** Sheet color only (the UI follows the system theme). */
    val paper: PaperTheme = PaperTheme.SYSTEM,
    /** A file ready to be shared with the Android share sheet. */
    val share: ShareRequest? = null,
    /** The underlined word the user tapped, with its other readings. */
    val doubt: DoubtMenu? = null,
    /** What the recognizer reads in the line being written (auto-convert), shown faintly above it. */
    val livePreview: LivePreview? = null,
)

/** Live reading of the line being written: [bounds] = the handwriting, page units. */
data class LivePreview(val pageId: PageId, val bounds: Bounds, val text: String)

/** The end of [box] from [textStart]: the text of the handwritten line [strokes] ([bounds]), converted last. */
private data class ConvertedTail(val pageId: PageId, val box: TextBox, val textStart: Int, val strokes: List<Stroke>, val bounds: Bounds)

/** A line drawn through typed [words] (box id → word), waiting for a second one. */
private data class FirstStrike(val pageId: PageId, val stroke: Stroke, val words: Set<Pair<TextBoxId, PlacedWord>>)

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

/** Strokes selected with the lasso on one page. */
data class Selection(val pageId: PageId, val strokeIds: Set<StrokeId>, val bounds: Bounds)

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
    /** A line just drawn through typed words: a second one over the same words deletes them. */
    private var firstStrike: FirstStrike? = null
    /** Text boxes the eraser went over in this gesture: the box before it, and its erased words (word, occurrence). */
    private val erasedWords = LinkedHashMap<TextBoxId, Pair<TextBox, MutableSet<Pair<String, Int>>>>()
    private val profile = HandwritingProfile()
    /** One conversion at a time: each one may extend the paragraph the previous one created. */
    private val conversion = Mutex()
    private val notebookId = NotebookId(UUID.fromString(notebookKey))
    private val clock: () -> Long = System::currentTimeMillis
    private val history = UndoHistory()
    private var eraseSession: EraseSession? = null

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Viewport kept here so it survives configuration changes; written by the canvas view, never observed. */
    var camera: Camera = Camera()

    init {
        viewModelScope.launch {
            val loaded = content.load(notebookId)
            _state.update { it.copy(document = EditorDocument(loaded.pages, loaded.strokes, loaded.textBoxes), loading = false) }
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
            settings.strikeToErase.collect { enabled -> _state.update { it.copy(strikeToErase = enabled) } }
        }
        viewModelScope.launch {
            settings.paperTheme.collect { paper -> _state.update { it.copy(paper = paper) } }
        }
        viewModelScope.launch {
            penPreferences.load()?.let { setup -> _state.update { it.copy(tools = it.tools.restoredFrom(setup)) } }
        }
        viewModelScope.launch {
            notebooks.observeTitle(notebookId).collect { title -> _state.update { it.copy(title = title.orEmpty()) } }
        }
    }

    fun addStroke(stroke: Stroke) {
        if (strikeThrough(stroke) || doubleStrike(stroke)) return
        val placed = stroke.copy(z = _state.value.document.nextZ(stroke.pageId))
        val edit = Edit(stroke.pageId, removed = emptyList(), added = listOf(placed))
        history.record(edit)
        applyAndSave(edit)
        appendPageIfLast(stroke.pageId)
        // A line through typed words waits for its twin: it must not be converted into an "I" meanwhile.
        val awaitingSecondLine = firstStrike?.stroke?.id == stroke.id
        if (_state.value.autoConvert && stroke.tool != ToolType.HIGHLIGHTER && !awaitingSecondLine) scheduleAutoConvert(placed)
    }

    /**
     * A straight line through handwritten words deletes them instead of being drawn; underlines and other strokes
     * are kept. One undoable edit. Returns true when the stroke was a strike-through.
     */
    private fun strikeThrough(stroke: Stroke): Boolean {
        if (!_state.value.strikeToErase || stroke.tool == ToolType.HIGHLIGHTER) return false
        val line = SelectionGeometry.strikeLine(stroke.points) ?: return false
        val struckStrokes = _state.value.document.strokesOf(stroke.pageId).filter { SelectionGeometry.strikes(line, it.points.bounds()) }
        if (struckStrokes.isEmpty()) return false
        val edit = Edit(stroke.pageId, struckStrokes, emptyList())
        history.record(edit)
        applyAndSave(edit)
        return true
    }

    /**
     * Two lines through typed words ("=") delete those words. The first line is kept as ink (it may be meant as
     * one); a second one over the same words within [DOUBLE_STRIKE_WINDOW] deletes the words and the first line,
     * in one undoable edit. A single line never deletes typed text, so a slip cannot lose it.
     */
    private fun doubleStrike(stroke: Stroke): Boolean {
        if (!_state.value.strikeToErase || stroke.tool == ToolType.HIGHLIGHTER) return false
        val line = SelectionGeometry.strikeLine(stroke.points) ?: return false.also { firstStrike = null }
        val struck = _state.value.document.textBoxesOf(stroke.pageId).associateWith { box ->
            metrics.words(box).filter { SelectionGeometry.strikes(line, it.bounds) }
        }.filterValues { it.isNotEmpty() }
        val first = firstStrike
        firstStrike = null
        if (struck.isEmpty()) return false
        val both = first?.takeIf { it.pageId == stroke.pageId && stroke.createdAtMillis - it.stroke.createdAtMillis <= DOUBLE_STRIKE_WINDOW }
            ?.words?.intersect(struck.keyed()).orEmpty()
        Log.d(TAG, "strike over typed words ${struck.values.flatten().map { it.word }}, second line: ${both.isNotEmpty()}")
        if (both.isEmpty()) {
            firstStrike = FirstStrike(stroke.pageId, stroke, struck.keyed())
            return false
        }
        // Only the words both lines went through.
        val doomed = struck.mapValues { (box, words) -> words.filter { (box.id to it) in both } }.filterValues { it.isNotEmpty() }
        val (removed, added) = doomed.map { (box, words) ->
            val text = Words.remove(box.text, words.map { it.word to it.occurrence })
            box to box.copy(text = text, doubts = box.doubtsStillIn(text)).takeIf { text.isNotBlank() }
        }.let { pairs -> pairs.map { it.first } to pairs.mapNotNull { it.second } }
        val firstLine = _state.value.document.strokesOf(stroke.pageId).filter { it.id == first!!.stroke.id }
        val edit = Edit(stroke.pageId, firstLine, emptyList(), textBoxesAdded = added, textBoxesRemoved = removed)
        history.record(edit)
        applyAndSave(edit)
        return true
    }

    private fun Map<TextBox, List<PlacedWord>>.keyed(): Set<Pair<TextBoxId, PlacedWord>> =
        flatMapTo(HashSet()) { (box, words) -> words.map { box.id to it } }

    /** Selects the handwritten line under a long-pressed point (typed text is edited with a simple tap). */
    fun onLongPress(pageId: PageId, x: Float, y: Float) {
        val doc = _state.value.document
        val line = SelectionGeometry.groupIntoLines(doc.strokesOf(pageId)).firstOrNull { strokes ->
            SelectionGeometry.boundsOf(strokes).inflate(LONG_PRESS_SLOP).let { b -> x in b.minX..b.maxX && y in b.minY..b.maxY }
        } ?: return
        _state.update { it.copy(selection = Selection(pageId, line.mapTo(HashSet()) { s -> s.id }, SelectionGeometry.boundsOf(line))) }
    }

    private fun boxBounds(box: TextBox): Bounds =
        Bounds(box.x, box.y, box.x + metrics.textWidth(box), box.y + metrics.height(box))

    // --- Automatic conversion (handwriting → text a moment after the pen stops) ---

    fun setAutoConvert(enabled: Boolean) {
        settings.setAutoConvert(enabled)
        if (enabled && _state.value.modelState != ModelState.Ready) _state.update { it.copy(askModelDownload = true) }
    }

    /**
     * Converts whole lines, so the recognizer sees each line in context: a line is converted when the pen moves
     * on to another line (or page), or after a pause longer than a thinking break.
     */
    private fun scheduleAutoConvert(stroke: Stroke) {
        if (_state.value.modelState != ModelState.Ready) return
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
        val text = prefix + TextPlacement.markdownOf(line)
        Log.d(TAG, "reread line: '${tail.box.text.substring(tail.textStart)}' + ${strokes.size} strokes -> '${TextPlacement.markdownOf(line)}'")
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
                y = bounds.minY,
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
        erasedWords.clear()
    }

    /**
     * The eraser went over a word of the text: only that word disappears (at once), as part of the same undoable
     * gesture. [occurrence] counts [word] in the text as it is shown now (earlier words of the gesture already gone).
     */
    fun eraseWord(id: TextBoxId, word: String, occurrence: Int) {
        val session = eraseSession ?: return
        val shown = _state.value.document.textBoxesOf(session.pageId).firstOrNull { it.id == id } ?: return
        val (original, erased) = erasedWords.getOrPut(id) { shown to mutableSetOf() }
        val left = Words.rangesOf(original.text, word).indices.filter { (word to it) !in erased }
        erased += word to (left.getOrNull(occurrence) ?: return)
        val text = Words.remove(original.text, erased)
        _state.update {
            it.copy(document = if (text.isBlank()) it.document.withoutTextBox(shown) else it.document.withTextBox(original.copy(text = text, doubts = original.doubtsStillIn(text))))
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
            textBoxesRemoved = erasedWords.values.map { it.first },
            textBoxesAdded = erasedWords.keys.mapNotNull { id -> boxes.firstOrNull { it.id == id } },
        )
        erasedWords.clear()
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

    /** Pen "switch tool" gesture: eraser ↔ last drawing tool. */
    fun toggleEraser() = updateTools { tools ->
        val next = if (tools.tool == EditorTool.Eraser) EditorTool.Draw(tools.drawType) else EditorTool.Eraser
        tools.select(next)
    }

    fun selectColor(type: ToolType, argb: Int) = updateTools { it.withColor(type, argb) }

    fun selectSize(type: ToolType, index: Int) = updateTools { it.withSizeIndex(type, index) }

    fun selectEraserMode(mode: EraserMode) = updateTools { it.copy(eraserMode = mode) }

    fun setToolbarCollapsed(collapsed: Boolean) = _state.update { it.copy(toolbarCollapsed = collapsed) }

    fun setBackground(pageIndex: Int, background: PageBackground) {
        val page = _state.value.document.pages.getOrNull(pageIndex)?.copy(background = background) ?: return
        _state.update { it.copy(document = it.document.withPage(page)) }
        content.setBackground(page)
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
        const val DOUBLE_STRIKE_WINDOW = 4_000L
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
    }

    @AssistedFactory
    interface Factory {
        fun create(notebookKey: String): EditorViewModel
    }
}
