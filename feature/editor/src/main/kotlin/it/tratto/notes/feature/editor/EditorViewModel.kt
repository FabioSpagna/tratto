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
    val message: EditorMessage? = null,
    val autoConvert: Boolean = false,
    val strikeToErase: Boolean = true,
    /** Sheet color only (the UI follows the system theme). */
    val paper: PaperTheme = PaperTheme.SYSTEM,
    /** A file ready to be shared with the Android share sheet. */
    val share: ShareRequest? = null,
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
    private val erasedBoxes = LinkedHashMap<TextBoxId, TextBox>()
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
            settings.autoConvert.collect { enabled -> _state.update { it.copy(autoConvert = enabled) } }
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
        if (strikeThrough(stroke)) return
        val placed = stroke.copy(z = _state.value.document.nextZ(stroke.pageId))
        val edit = Edit(stroke.pageId, removed = emptyList(), added = listOf(placed))
        history.record(edit)
        applyAndSave(edit)
        appendPageIfLast(stroke.pageId)
        if (_state.value.autoConvert && stroke.tool != ToolType.HIGHLIGHTER) scheduleAutoConvert(placed)
    }

    /**
     * A straight line through words deletes them (handwriting and typed text) instead of being drawn; underlines
     * and other strokes are kept. One undoable edit. Returns true when the stroke was a strike-through.
     */
    private fun strikeThrough(stroke: Stroke): Boolean {
        if (!_state.value.strikeToErase || stroke.tool == ToolType.HIGHLIGHTER) return false
        val line = SelectionGeometry.strikeLine(stroke.points) ?: return false
        val doc = _state.value.document
        val struckStrokes = doc.strokesOf(stroke.pageId).filter { SelectionGeometry.strikes(line, it.points.bounds()) }
        val struckBoxes = doc.textBoxesOf(stroke.pageId).filter { SelectionGeometry.strikes(line, boxBounds(it)) }
        if (struckStrokes.isEmpty() && struckBoxes.isEmpty()) return false
        val edit = Edit(stroke.pageId, struckStrokes, emptyList(), textBoxesRemoved = struckBoxes)
        history.record(edit)
        applyAndSave(edit)
        return true
    }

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
    }

    private fun startsAnotherLine(stroke: Stroke): Boolean {
        val pageId = autoPending.values.firstOrNull() ?: return false
        if (pageId != stroke.pageId) return true
        val pending = _state.value.document.strokesOf(pageId).filter { it.id in autoPending }
        val b = stroke.points.bounds()
        // Accents, "i" dots and "t" bars are added after the word: they finish the line, never start another one.
        if (SelectionGeometry.isMark(b, SelectionGeometry.typicalHeight(pending))) return false
        val line = SelectionGeometry.groupIntoLines(pending).lastOrNull() ?: return false
        val current = SelectionGeometry.boundsOf(line)
        return (b.minY + b.maxY) / 2 > current.maxY || b.maxY < current.minY
    }

    /** Converts what is pending in its own job, so a new stroke never cancels a conversion halfway. */
    private fun flushAutoConvert() {
        autoJob?.cancel()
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
        val strokes = if (keepDrawings) DrawingFilter.split(selected, pageStrokes, profile.usualHeight()).text else selected
        Log.d(TAG, "convert: selected=${selected.size} kept as text=${strokes.size} usualLineHeight=${profile.usualHeight()}")
        if (strokes.isEmpty()) return false
        val lines = recognizeLines(pageId, strokes)
        Log.d(TAG, "convert: ${lines.size} line(s): " + lines.joinToString { "'${it.text}' ${it.style} h=${(it.bounds.maxY - it.bounds.minY).toInt()}" })
        if (lines.isEmpty()) return false
        placeText(pageId, strokes, lines)
        return true
    }

    private suspend fun recognizeLines(pageId: PageId, strokes: List<Stroke>): List<ConvertedLine> {
        val groups = SelectionGeometry.groupIntoLines(strokes)
        var context = textBefore(pageId, SelectionGeometry.boundsOf(groups.first()))
        return groups.mapNotNull { line ->
            val candidates = recognizer.candidates(line, preContext = context)
            val text = corrector.choose(candidates, recognizer.language, context)?.trim().orEmpty()
            Log.d(TAG, "line: ${line.size} strokes candidates=${candidates.size} chosen='$text'")
            if (text.isEmpty()) return@mapNotNull null
            context = "$context $text".takeLast(PRE_CONTEXT_CHARS)
            ConvertedLine(text, SelectionGeometry.boundsOf(line), profile.classify(line))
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
    private fun placeText(pageId: PageId, strokes: List<Stroke>, lines: List<ConvertedLine>) {
        val markdown = TextPlacement.join(lines)
        val bounds = SelectionGeometry.boundsOf(strokes)
        val boxes = _state.value.document.textBoxesOf(pageId)
        val continuation = TextPlacement.continuation(boxes, lines.first(), TextPlacement.markdownOf(lines.first()), metrics::height)
        val (removedBox, addedBox) = if (continuation != null) {
            val box = continuation.box
            box to box.copy(text = box.text + continuation.separator + markdown, width = maxOf(box.width, bounds.maxX - box.x))
        } else {
            null to TextBox(
                id = TextBoxId.new(),
                pageId = pageId,
                x = bounds.minX,
                y = bounds.minY,
                width = (bounds.maxX - bounds.minX).coerceAtLeast(MIN_TEXT_WIDTH),
                text = markdown,
            )
        }
        Log.d(TAG, "place: " + (continuation?.let { "append to '${it.box.text.takeLast(30)}' with '${it.separator}'" } ?: "new box") + " -> '${addedBox.text}'")
        val edit = Edit(pageId, strokes, emptyList(), textBoxesAdded = listOf(addedBox), textBoxesRemoved = listOfNotNull(removedBox))
        history.record(edit)
        applyAndSave(edit)
    }

    fun beginErase(pageId: PageId) {
        eraseSession = EraseSession(pageId, _state.value.tools.eraserMode, clock)
        erasedBoxes.clear()
    }

    /** The eraser touched a text box: it disappears now and is part of the same undoable gesture. */
    fun eraseTextBox(id: TextBoxId) {
        val session = eraseSession ?: return
        val box = _state.value.document.textBoxesOf(session.pageId).firstOrNull { it.id == id } ?: return
        erasedBoxes[id] = box
        _state.update { it.copy(document = it.document.withoutTextBox(box)) }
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
        val edit = session.toEdit(_state.value.document.strokesOf(session.pageId))
            .copy(textBoxesRemoved = erasedBoxes.values.toList())
        erasedBoxes.clear()
        if (edit.isEmpty) return // nothing erased: keep undo on the page last edited
        history.record(edit)
        content.saveStrokeEdit(edit.pageId, edit.removed, edit.added)
        edit.textBoxesRemoved.forEach { content.deleteTextBox(it.id) }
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
        val box = _state.value.document.textBoxes.values.flatten().firstOrNull { it.id == id } ?: return
        _state.update { it.copy(editingTextBox = box, textDraft = box.text) }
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
            commitBoxEdit(Edit(old.pageId, emptyList(), emptyList(), textBoxesAdded = listOf(old.copy(text = trimmed)), textBoxesRemoved = listOf(old)))
        }
    }

    /** Words the user added or corrected by hand (e.g. "Fabro" → "Fabio") enrich the personal dictionary. */
    private fun learnWords(before: String, after: String) {
        val old = WORD.findAll(before).map { it.value }.toSet()
        val added = WORD.findAll(after).map { it.value }.filterNot { it in old }.toList()
        if (added.isNotEmpty()) viewModelScope.launch { corrector.learn(added, recognizer.language) }
    }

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
        const val AUTO_CONVERT_DELAY = 2_500L
        const val PRE_CONTEXT_CHARS = 40
        const val TAG = "TrattoConvert"
        val WORD = Regex("\\p{L}+")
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
