package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.core.recognition.ModelState
import it.tratto.notes.feature.editor.EditorViewModel
import it.tratto.notes.feature.editor.ExportKind
import it.tratto.notes.feature.editor.canvas.TextBoxScreen
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.designsystem.theme.DarkTrattoColors
import it.tratto.notes.core.designsystem.theme.LightTrattoColors
import androidx.compose.foundation.isSystemInDarkTheme
import it.tratto.notes.feature.editor.tools.EditorTool

/** Full-screen page editor: the page in the centre, a slim collapsible toolbar on the left. */
@Composable
fun EditorScreen(
    notebookKey: String,
    onBack: () -> Unit,
    focusPage: Int = -1,
    focusBounds: List<Float>? = null,
    viewModel: EditorViewModel = hiltViewModel<EditorViewModel, EditorViewModel.Factory>(
        creationCallback = { factory -> factory.create(notebookKey) },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var visiblePage by remember { mutableIntStateOf(0) }
    val pageCount = state.document.pages.size
    var openPanel by rememberSaveable { mutableStateOf<ToolbarPanel?>(null) }
    val anchors = remember { mutableStateMapOf<ToolbarPanel, Float>() }
    var editScreen by remember { mutableStateOf<TextBoxScreen?>(null) }
    val pageActions = remember(viewModel) {
        object : PageActions {
            override fun setBackground(background: PageBackground) = viewModel.setBackground(visiblePage, background)
            override fun addPageAfter() = viewModel.addPageAfter(visiblePage)
            override fun movePage(delta: Int) = viewModel.movePage(visiblePage, delta)
            override fun deletePage() = viewModel.deletePage(visiblePage)
            override fun export(kind: ExportKind) = viewModel.export(kind, visiblePage)
        }
    }

    Box(Modifier.fillMaxSize()) {
        EditorCanvas(
            state = state,
            viewModel = viewModel,
            onVisiblePageChanged = { index, _ -> visiblePage = index },
            focusPage = focusPage,
            focusBounds = focusBounds,
            onTextBoxScreen = { editScreen = it },
            onCameraMoved = viewModel::finishTextEditing,
        )
        val editing = state.editingTextBox
        val screen = editScreen
        if (editing != null && screen != null) {
            val darkSheet = when (state.paper) {
                PaperTheme.SYSTEM -> isSystemInDarkTheme()
                PaperTheme.LIGHT -> false
                PaperTheme.DARK -> true
            }
            key(editing.id) {
                InlineTextEditor(
                    box = editing,
                    screen = screen,
                    inkColor = if (darkSheet) DarkTrattoColors.ink else LightTrattoColors.ink,
                    text = state.textDraft,
                    onTextChange = viewModel::onTextDraftChange,
                    onDone = viewModel::finishTextEditing,
                    onDelete = viewModel::deleteTextBox,
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            EditorTopBar(
                title = state.title,
                pageNumber = (visiblePage + 1).coerceAtMost(pageCount),
                pageCount = pageCount,
                currentBackground = state.document.pages.getOrNull(visiblePage)?.background,
                actions = pageActions,
                modelLabel = modelStatusLabel(state.modelState, state.recognitionLanguage),
                autoConvert = state.autoConvert,
                onToggleAutoConvert = { viewModel.setAutoConvert(!state.autoConvert) },
                onModelClick = {
                    if (state.modelState != ModelState.Ready && state.modelState != ModelState.Downloading) viewModel.convertSelectionOrAskModel()
                },
                onBack = onBack,
            )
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
                        onAnchor = { panel, y -> anchors[panel] = y },
                    )
                    openPanel?.let { panel ->
                        val top = with(LocalDensity.current) { (anchors[panel] ?: 0f).toDp() }
                        ToolPanel(
                            panel = panel,
                            tools = state.tools,
                            onSelectColor = viewModel::selectColor,
                            onSelectSize = viewModel::selectSize,
                            onSelectEraserMode = viewModel::selectEraserMode,
                            modifier = Modifier.padding(start = 8.dp, top = top),
                        )
                    }
                }
            }
        }
        if (state.selection != null) {
            SelectionBar(
                recognizing = state.recognizing,
                onConvert = viewModel::convertSelection,
                onDelete = viewModel::deleteSelection,
                onCancel = viewModel::clearSelection,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
            )
        }
    }

    if (state.askModelDownload) {
        ModelDownloadDialog(state.recognitionLanguage, onConfirm = viewModel::confirmModelDownload, onDismiss = viewModel::dismissModelDownload)
    }
    state.message?.let { MessageDialog(it, onDismiss = viewModel::dismissMessage) }
    val context = LocalContext.current
    LaunchedEffect(state.share) {
        state.share?.let { request ->
            context.startActivity(viewModel.shareIntent(request))
            viewModel.shareStarted()
        }
    }
}

private fun ToolbarPanel?.toggle(panel: ToolbarPanel): ToolbarPanel? = if (this == panel) null else panel
