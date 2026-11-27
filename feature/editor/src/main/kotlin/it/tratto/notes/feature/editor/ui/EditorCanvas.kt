package it.tratto.notes.feature.editor.ui

import android.graphics.RectF
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.designsystem.theme.DarkTrattoColors
import it.tratto.notes.core.designsystem.theme.LightTrattoColors
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.data.PaperTheme
import androidx.compose.foundation.isSystemInDarkTheme
import it.tratto.notes.feature.editor.EditorUiState
import it.tratto.notes.feature.editor.EditorViewModel
import it.tratto.notes.feature.editor.canvas.CanvasColors
import it.tratto.notes.feature.editor.canvas.CanvasListener
import it.tratto.notes.feature.editor.canvas.InkCanvasView
import it.tratto.notes.feature.editor.canvas.LivePreviewText
import it.tratto.notes.feature.editor.canvas.PenMode
import it.tratto.notes.feature.editor.canvas.PenSettings
import it.tratto.notes.feature.editor.canvas.SelectionBox
import it.tratto.notes.feature.editor.canvas.TextBoxScreen
import it.tratto.notes.feature.editor.document.Camera
import it.tratto.notes.feature.editor.document.EraserMode
import it.tratto.notes.feature.editor.tools.EditorTool

/** Hosts the View-based ink canvas (front-buffered low-latency rendering needs a View). */
@Composable
internal fun EditorCanvas(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onVisiblePageChanged: (index: Int, count: Int) -> Unit,
    focusPage: Int = -1,
    focusBounds: List<Float>? = null,
    onTextBoxScreen: (TextBoxScreen) -> Unit = {},
    onDoubtScreen: (Offset) -> Unit = {},
    onCameraMoved: () -> Unit = {},
    onSelectionScreen: (RectF?) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val currentOnVisiblePageChanged by rememberUpdatedState(onVisiblePageChanged)
    val currentOnTextBoxScreen by rememberUpdatedState(onTextBoxScreen)
    val currentOnDoubtScreen by rememberUpdatedState(onDoubtScreen)
    val currentOnCameraMoved by rememberUpdatedState(onCameraMoved)
    val currentOnSelectionScreen by rememberUpdatedState(onSelectionScreen)
    val listener = remember(viewModel) {
        object : CanvasListener {
            override fun onStrokeFinished(stroke: Stroke) = viewModel.addStroke(stroke)
            override fun onEraseStart(pageId: PageId) = viewModel.beginErase(pageId)
            override fun onErase(circle: EraserCircle) = viewModel.eraseAt(circle)
            override fun onEraseEnd() = viewModel.endErase()
            override fun onCameraChanged(camera: Camera) {
                if (camera != viewModel.camera) currentOnCameraMoved()
                viewModel.camera = camera
            }
            override fun onVisiblePageChanged(index: Int, count: Int) = currentOnVisiblePageChanged(index, count)
            override fun onPenToolSwitch() = viewModel.onPenDoubleTap()
            override fun onLasso(pageId: PageId, polygon: FloatArray) = viewModel.onLasso(pageId, polygon)
            override fun onTextBoxTapped(id: TextBoxId, screen: TextBoxScreen) {
                currentOnTextBoxScreen(screen)
                viewModel.onTextBoxTapped(id)
            }
            override fun onWordTapped(id: TextBoxId, word: String, occurrence: Int, screenX: Float, screenY: Float, screen: TextBoxScreen) {
                currentOnTextBoxScreen(screen)
                currentOnDoubtScreen(Offset(screenX, screenY))
                viewModel.onWordTapped(id, word, occurrence)
            }
            override fun onErasePiece(id: TextBoxId, shown: IntRange) = viewModel.erasePiece(id, shown)
            override fun onEraseWords(pageId: PageId, strokeIds: Set<StrokeId>, pieces: Map<TextBoxId, List<IntRange>>) =
                viewModel.eraseWords(pageId, strokeIds, pieces)
            override fun onEmptyTap() = viewModel.onEmptyTap()
            override fun onPageTouched() = viewModel.dismissDoubt()
            override fun hasWordAt(pageId: PageId, x: Float, y: Float) = viewModel.hasWordAt(pageId, x, y)
            override fun onLongPress(pageId: PageId, x: Float, y: Float) = viewModel.onLongPress(pageId, x, y)
            override fun onSelectionHandle(start: Boolean, x: Float, y: Float) = viewModel.dragSelectionHandle(start, x, y)
            override fun onSelectionHandleEnd() = viewModel.endHandleDrag()
            override fun onSelectionMoved(dx: Float, dy: Float) = viewModel.moveSelection(dx, dy)
            override fun onSelectionScreen(rect: RectF?) = currentOnSelectionScreen(rect)
        }
    }
    val tokens = TrattoTheme.colors
    val darkSheet = when (state.paper) {
        PaperTheme.SYSTEM -> isSystemInDarkTheme()
        PaperTheme.LIGHT -> false
        PaperTheme.DARK -> true
    }
    val sheet = if (darkSheet) DarkTrattoColors else LightTrattoColors
    val colors = CanvasColors(
        paper = sheet.paper.toArgb(),
        desk = tokens.paperAlt.toArgb(),
        hairline = sheet.hairline.toArgb(),
        darkInk = sheet.ink.toArgb(),
        darkPaper = darkSheet,
        accent = sheet.accent.toArgb(),
        danger = sheet.danger.toArgb(),
    )
    val tools = state.tools
    val pen = PenSettings(
        type = tools.drawType,
        colorArgb = tools.settingOf(tools.drawType).colorArgb,
        size = tools.sizeOf(tools.drawType),
        mode = when (tools.tool) {
            EditorTool.Eraser -> PenMode.ERASE
            EditorTool.Lasso -> PenMode.LASSO
            is EditorTool.Draw -> PenMode.DRAW
        },
        scribbleErase = state.scribbleToErase,
        eraseArea = tools.eraserMode == EraserMode.AREA,
        sideButton = state.sideButton,
        highlighterArgb = tools.settingOf(ToolType.HIGHLIGHTER).colorArgb,
        highlighterSize = tools.sizeOf(ToolType.HIGHLIGHTER),
        pressureExponent = state.pressureCurve.exponent,
    )
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context -> InkCanvasView(context, listener).also { it.camera = viewModel.camera } },
        update = { view ->
            view.render(state.document, pen, colors, state.selection?.let { SelectionBox(it.pageId, it.bounds, it.strokeIds, it.words?.areas) }, state.editingTextBox?.id,
                state.livePreview?.let { LivePreviewText(it.pageId, it.bounds, it.text) },
            )
            if (!focused && focusPage >= 0 && focusBounds != null && state.document.pages.size > focusPage) {
                focused = true
                view.focusOn(focusPage, focusBounds)
            }
        },
    )
}
