package it.tratto.notes.feature.editor

import android.content.Intent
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
) : ViewModel() {
    /** Strokes written since the last automatic conversion, and the text box they would continue. */
    private val autoPending = LinkedHashMap<StrokeId, PageId>()
    private var autoJob: Job? = null
    private var lastAutoBox: TextBoxId? = null
    private val erasedBoxes = LinkedHashMap<TextBoxId, TextBox>()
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

    private fun boxBounds(box: TextBox): Bounds {
        val lines = box.text.lines()
        val textWidth = (lines.maxOf { it.length } * box.fontSize * CHAR_WIDTH).coerceAtMost(box.width)
        return Bounds(box.x, box.y, box.x + textWidth, box.y + lines.size * box.fontSize * LINE_HEIGHT)
    }

    // --- Automatic conversion (handwriting → text a moment after the pen stops) ---

    fun setAutoConvert(enabled: Boolean) {
        settings.setAutoConvert(enabled)
        if (enabled && _state.value.modelState != ModelState.Ready) _state.update { it.copy(askModelDownload = true) }
    }

    private fun scheduleAutoConvert(stroke: Stroke) {
        if (_state.value.modelState != ModelState.Ready) return
        autoPending[stroke.id] = stroke.pageId
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            delay(AUTO_CONVERT_DELAY)
            convertPending()
        }
    }

    private suspend fun convertPending() {
        val byPage = autoPending.entries.groupBy({ it.value }, { it.key })
        autoPending.clear()
        for ((pageId, ids) in byPage) {
            val idSet = ids.toSet()
            val strokes = _state.value.document.strokesOf(pageId).filter { it.id in idSet }
            if (strokes.isEmpty()) continue
            val previous = lastAutoBox?.let { id -> _state.value.document.textBoxesOf(pageId).firstOrNull { it.id == id } }
            var context = previous?.text.orEmpty()
            val raw = SelectionGeometry.groupIntoLines(strokes).mapNotNull { line ->
                recognizer.recognize(line, preContext = context)?.also { context = it }
            }.joinToString(" ")
            val text = corrector.correct(raw, recognizer.language).trim()
            if (text.isEmpty()) continue
            val bounds = SelectionGeometry.boundsOf(strokes)
            val selection = Selection(pageId, idSet, bounds)
            if (previous != null && continuesLine(previous, bounds)) {
                val merged = previous.copy(
                    text = previous.text + " " + text,
                    width = maxOf(previous.width, bounds.maxX - previous.x),
                )
                commitTextEdit(selection, removedBox = previous, addedBox = merged)
            } else {
                commitTextEdit(selection, removedBox = null, addedBox = newTextBox(selection, text))
            }
        }
    }

    /** True when [bounds] sits on the same line as [box] and to its right (or wraps just below it). */
    private fun continuesLine(box: TextBox, bounds: Bounds): Boolean {
        val lines = box.text.count { it == '\n' } + 1 + (box.text.length * box.fontSize * 0.5f / box.width).toInt()
        val bottom = box.y + lines * box.fontSize * LINE_HEIGHT
        val overlapsVertically = bounds.minY <= bottom + box.fontSize && bounds.maxY >= box.y
        return overlapsVertically && bounds.minX >= box.x - box.fontSize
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

    /** Replaces the selected handwriting with typed text in one undoable step (undo brings the handwriting back). */
    private fun replaceWithText(selection: Selection, text: String) {
        commitTextEdit(selection, removedBox = null, addedBox = newTextBox(selection, text))
        clearSelection()
    }

    private fun newTextBox(selection: Selection, text: String): TextBox {
        val bounds = selection.bounds
        return TextBox(
            id = TextBoxId.new(),
            pageId = selection.pageId,
            x = bounds.minX,
            y = bounds.minY,
            width = (bounds.maxX - bounds.minX).coerceAtLeast(MIN_TEXT_WIDTH),
            text = text,
            fontSize = handwritingFontSize(selection),
        )
    }

    /** Typed text as big as the handwriting: the median height of the handwritten lines. */
    private fun handwritingFontSize(selection: Selection): Float {
        val strokes = _state.value.document.strokesOf(selection.pageId).filter { it.id in selection.strokeIds }
        val heights = SelectionGeometry.groupIntoLines(strokes)
            .map { line -> SelectionGeometry.boundsOf(line).let { it.maxY - it.minY } }
            .sorted()
        val median = heights.getOrNull(heights.size / 2) ?: TextBox.DEFAULT_FONT_SIZE
        return (median * FONT_TO_LINE).coerceIn(MIN_FONT, MAX_FONT)
    }

    /** Removes the selected strokes and adds/updates a text box, as one undoable edit. */
    private fun commitTextEdit(selection: Selection, removedBox: TextBox?, addedBox: TextBox) {
        val removed = _state.value.document.strokesOf(selection.pageId).filter { it.id in selection.strokeIds }
        val edit = Edit(selection.pageId, removed, emptyList(), textBoxesAdded = listOf(addedBox), textBoxesRemoved = listOfNotNull(removedBox))
        history.record(edit)
        applyAndSave(edit)
        lastAutoBox = addedBox.id
    }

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
        if (trimmed.isEmpty()) {
            commitBoxEdit(Edit(old.pageId, emptyList(), emptyList(), textBoxesRemoved = listOf(old)))
        } else {
            commitBoxEdit(Edit(old.pageId, emptyList(), emptyList(), textBoxesAdded = listOf(old.copy(text = trimmed)), textBoxesRemoved = listOf(old)))
        }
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
            val strokes = _state.value.document.strokesOf(selection.pageId).filter { it.id in selection.strokeIds }
            var previous = ""
            val raw = SelectionGeometry.groupIntoLines(strokes).mapNotNull { line ->
                recognizer.recognize(line, preContext = previous)?.also { previous = it }
            }.joinToString("\n")
            val text = corrector.correct(raw, recognizer.language).trim()
            _state.update { it.copy(recognizing = false) }
            if (text.isEmpty()) {
                _state.update { it.copy(message = EditorMessage.NOTHING_RECOGNIZED) }
            } else {
                replaceWithText(selection, text)
            }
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
        const val FONT_TO_LINE = 0.9f
        const val MIN_FONT = 14f
        const val MAX_FONT = 160f
        const val AUTO_CONVERT_DELAY = 1_000L
        const val MIME_PDF = "application/pdf"
        const val MIME_TEXT = "text/plain"
        const val LINE_HEIGHT = 1.15f
        const val LONG_PRESS_SLOP = 12f
        const val CHAR_WIDTH = 0.55f
    }

    @AssistedFactory
    interface Factory {
        fun create(notebookKey: String): EditorViewModel
    }
}
