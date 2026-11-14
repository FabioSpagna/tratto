package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.tratto.notes.feature.editor.EditorViewModel
import it.tratto.notes.feature.editor.tools.EditorTool

/** Full-screen page editor: the page in the centre, a slim collapsible toolbar on the left. */
@Composable
fun EditorScreen(onBack: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var visiblePage by remember { mutableIntStateOf(0) }
    var pageCount by remember { mutableIntStateOf(state.document.pages.size) }
    var openPanel by rememberSaveable { mutableStateOf<ToolbarPanel?>(null) }

    Box(Modifier.fillMaxSize()) {
        EditorCanvas(
            state = state,
            viewModel = viewModel,
            onVisiblePageChanged = { index, count ->
                visiblePage = index
                pageCount = count
            },
        )
        Column(Modifier.fillMaxSize()) {
            EditorTopBar(pageNumber = visiblePage + 1, pageCount = pageCount, onBack = onBack)
            Row(Modifier.safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.Top) {
                if (state.toolbarCollapsed) {
                    ExpandToolbarButton(onClick = { viewModel.setToolbarCollapsed(false) })
                } else {
                    EditorToolbar(
                        tools = state.tools,
                        canUndo = state.canUndo,
                        canRedo = state.canRedo,
                        openPanel = openPanel,
                        onSelectTool = { tool ->
                            val reselectingEraser = tool == EditorTool.Eraser && state.tools.tool == EditorTool.Eraser
                            openPanel = if (reselectingEraser) openPanel.toggle(ToolbarPanel.ERASER) else null
                            viewModel.selectTool(tool)
                        },
                        onTogglePanel = { panel -> openPanel = openPanel.toggle(panel) },
                        onUndo = viewModel::undo,
                        onRedo = viewModel::redo,
                        onCollapse = {
                            openPanel = null
                            viewModel.setToolbarCollapsed(true)
                        },
                    )
                    openPanel?.let { panel ->
                        ToolPanel(
                            panel = panel,
                            tools = state.tools,
                            onSelectColor = viewModel::selectColor,
                            onSelectSize = viewModel::selectSize,
                            onSelectEraserMode = viewModel::selectEraserMode,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun ToolbarPanel?.toggle(panel: ToolbarPanel): ToolbarPanel? = if (this == panel) null else panel
