package it.tratto.notes.feature.editor

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.inkcodec.EraserCircle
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
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EditorUiState(
    val document: EditorDocument,
    val tools: ToolState = ToolState(),
    /** Page whose history undo/redo act on: the page last edited. */
    val activePageId: PageId = document.pages.first().id,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val toolbarCollapsed: Boolean = false,
)

/**
 * Editor state holder. Phase 1 keeps the notebook in memory (persistence arrives in phase 2): the state survives
 * rotation and window resizes, not process death.
 */
@HiltViewModel
class EditorViewModel @Inject constructor() : ViewModel() {
    private val clock: () -> Long = System::currentTimeMillis
    private val history = UndoHistory()
    private var eraseSession: EraseSession? = null

    private val _state = MutableStateFlow(EditorUiState(EditorDocument.blank(INITIAL_PAGES)))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Viewport kept here so it survives rotation; written by the canvas view, never observed. */
    var camera: Camera = Camera()

    fun addStroke(stroke: Stroke) {
        val placed = stroke.copy(z = _state.value.document.nextZ(stroke.pageId))
        val edit = Edit(stroke.pageId, removed = emptyList(), added = listOf(placed))
        history.record(edit)
        applyEdit(edit, appendPageIfLast = true)
    }

    fun beginErase(pageId: PageId) {
        eraseSession = EraseSession(pageId, _state.value.tools.eraserMode, clock)
    }

    /** Erases on the gesture's page with [circle] in page coordinates. */
    fun eraseAt(circle: EraserCircle) {
        val session = eraseSession ?: return
        val strokes = _state.value.document.strokesOf(session.pageId)
        session.eraseAt(strokes, circle)?.let { applyEdit(it) }
    }

    fun endErase() {
        val session = eraseSession ?: return
        eraseSession = null
        val edit = session.toEdit(_state.value.document.strokesOf(session.pageId))
        if (edit.isEmpty) return // nothing erased: keep undo on the page last edited
        history.record(edit)
        refreshHistoryFlags(session.pageId)
    }

    fun undo() = replay(history::undo)

    fun redo() = replay(history::redo)

    fun selectTool(tool: EditorTool) = _state.update { it.copy(tools = it.tools.select(tool)) }

    /** Pen "switch tool" gesture: eraser ↔ last drawing tool. */
    fun toggleEraser() = _state.update { state ->
        val tools = state.tools
        val next = if (tools.tool == EditorTool.Eraser) EditorTool.Draw(tools.drawType) else EditorTool.Eraser
        state.copy(tools = tools.select(next))
    }

    fun selectColor(type: ToolType, argb: Int) = _state.update { it.copy(tools = it.tools.withColor(type, argb)) }

    fun selectSize(type: ToolType, index: Int) = _state.update { it.copy(tools = it.tools.withSizeIndex(type, index)) }

    fun selectEraserMode(mode: EraserMode) = _state.update { it.copy(tools = it.tools.copy(eraserMode = mode)) }

    fun setToolbarCollapsed(collapsed: Boolean) = _state.update { it.copy(toolbarCollapsed = collapsed) }

    private fun replay(next: (PageId) -> Edit?) {
        val edit = next(_state.value.activePageId) ?: return
        applyEdit(edit)
    }

    private fun applyEdit(edit: Edit, appendPageIfLast: Boolean = false) {
        _state.update { state ->
            var document = state.document.apply(edit)
            if (appendPageIfLast && document.pages.last().id == edit.pageId) document = document.withPageAppended()
            state.copy(
                document = document,
                activePageId = edit.pageId,
                canUndo = history.canUndo(edit.pageId),
                canRedo = history.canRedo(edit.pageId),
            )
        }
    }

    private fun refreshHistoryFlags(pageId: PageId) = _state.update {
        it.copy(activePageId = pageId, canUndo = history.canUndo(pageId), canRedo = history.canRedo(pageId))
    }

    companion object {
        /** A new notebook starts with two blank pages; writing on the last page appends a new one. */
        const val INITIAL_PAGES = 2
    }
}
