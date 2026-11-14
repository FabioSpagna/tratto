package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import it.tratto.notes.core.inkcodec.EraserCircle
import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.TextBoxId
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.editor.EditorUiState
import it.tratto.notes.feature.editor.EditorViewModel
import it.tratto.notes.feature.editor.canvas.CanvasColors
import it.tratto.notes.feature.editor.canvas.CanvasListener
import it.tratto.notes.feature.editor.canvas.InkCanvasView
import it.tratto.notes.feature.editor.canvas.PenMode
import it.tratto.notes.feature.editor.canvas.PenSettings
import it.tratto.notes.feature.editor.canvas.SelectionBox
import it.tratto.notes.feature.editor.document.Camera
import it.tratto.notes.feature.editor.tools.EditorTool

/** Hosts the View-based ink canvas (front-buffered low-latency rendering needs a View). */
@Composable
internal fun EditorCanvas(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onVisiblePageChanged: (index: Int, count: Int) -> Unit,
    focusPage: Int = -1,
    focusBounds: List<Float>? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val currentOnVisiblePageChanged by rememberUpdatedState(onVisiblePageChanged)
    val listener = remember(viewModel) {
        object : CanvasListener {
            override fun onStrokeFinished(stroke: Stroke) = viewModel.addStroke(stroke)
            override fun onEraseStart(pageId: PageId) = viewModel.beginErase(pageId)
            override fun onErase(circle: EraserCircle) = viewModel.eraseAt(circle)
            override fun onEraseEnd() = viewModel.endErase()
            override fun onCameraChanged(camera: Camera) {
                viewModel.camera = camera
            }
            override fun onVisiblePageChanged(index: Int, count: Int) = currentOnVisiblePageChanged(index, count)
            override fun onPenToolSwitch() = viewModel.toggleEraser()
            override fun onLasso(pageId: PageId, polygon: FloatArray) = viewModel.onLasso(pageId, polygon)
            override fun onTextBoxTapped(id: TextBoxId) = viewModel.onTextBoxTapped(id)
            override fun onEmptyTap() = viewModel.clearSelection()
        }
    }
    val tokens = TrattoTheme.colors
    val colors = CanvasColors(
        paper = tokens.paper.toArgb(),
        desk = tokens.paperAlt.toArgb(),
        hairline = tokens.hairline.toArgb(),
        darkInk = tokens.ink.toArgb(),
        darkPaper = tokens.paper.luminance() < 0.5f,
        accent = tokens.accent.toArgb(),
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
    )
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context -> InkCanvasView(context, listener).also { it.camera = viewModel.camera } },
        update = { view ->
            view.render(state.document, pen, colors, state.selection?.let { SelectionBox(it.pageId, it.bounds) })
            if (!focused && focusPage >= 0 && focusBounds != null && state.document.pages.size > focusPage) {
                focused = true
                view.focusOn(focusPage, focusBounds)
            }
        },
    )
}
