package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.fillMaxWidth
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
    var doubtAnchor by remember { mutableStateOf(Offset.Zero) }
    var selectionAnchor by remember { mutableStateOf<Offset?>(null) }
    val pageActions = remember(viewModel) {
        object : PageActions {
            override fun setBackground(background: PageBackground) = viewModel.setBackground(visiblePage, background)
            override fun addPageAfter() = viewModel.addPageAfter(visiblePage)
            override fun movePage(delta: Int) = viewModel.movePage(visiblePage, delta)
            override fun deletePage() = viewModel.deletePage(visiblePage)
            override fun export(kind: ExportKind) = viewModel.export(kind, visiblePage)
        }
    }

    val darkSheet = when (state.paper) {
        PaperTheme.SYSTEM -> isSystemInDarkTheme()
        PaperTheme.LIGHT -> false
        PaperTheme.DARK -> true
    }
    CompositionLocalProvider(LocalDarkSheet provides darkSheet) {
    Column(Modifier.fillMaxSize()) {
        EditorTopBar(
            title = state.title,
            pageNumber = (visiblePage + 1).coerceAtMost(pageCount),
            pageCount = pageCount,
            currentBackground = state.document.pages.getOrNull(visiblePage)?.background,
            actions = pageActions,
            modelLabel = modelStatusLabel(state.modelState, state.recognitionLanguage),
            modelNeedsAction = state.modelState == ModelState.Absent,
            autoConvert = state.autoConvert,
            onToggleAutoConvert = { viewModel.setAutoConvert(!state.autoConvert) },
            onModelClick = {
                if (state.modelState != ModelState.Ready && state.modelState != ModelState.Downloading) viewModel.convertSelectionOrAskModel()
            },
            onBack = onBack,
            tools = {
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
                        onAnchor = { panel, x -> anchors[panel] = x },
                    )
                }
            },
        )
        // The pages start below the bar, never under it.
        Box(Modifier.fillMaxWidth().weight(1f)) {
        EditorCanvas(
            state = state,
            viewModel = viewModel,
            onVisiblePageChanged = { index, _ -> visiblePage = index },
            focusPage = focusPage,
            focusBounds = focusBounds,
            onTextBoxScreen = { editScreen = it },
            onDoubtScreen = { doubtAnchor = it },
            onSelectionScreen = { rect -> selectionAnchor = rect?.let { Offset(it.left, it.bottom) } },
            onCameraMoved = {
                viewModel.dismissDoubt()
                viewModel.finishTextEditing()
            },
        )
        state.doubt?.let { menu ->
            DoubtMenuBar(
                menu = menu,
                anchor = doubtAnchor,
                onChoose = viewModel::chooseAlternative,
                onKeep = viewModel::keepDoubtWord,
                onEdit = viewModel::editWord,
                onRestore = viewModel::restoreHandwriting,
            )
        }
        val editing = state.editingTextBox
        val screen = editScreen
        if (editing != null && screen != null) {
            key(editing.id) {
                InlineTextEditor(
                    box = editing,
                    screen = screen,
                    inkColor = if (darkSheet) DarkTrattoColors.ink else LightTrattoColors.ink,
                    text = state.textDraft,
                    onTextChange = viewModel::onTextDraftChange,
                    onDone = viewModel::finishTextEditing,
                    onDelete = viewModel::deleteTextBox,
                    selection = state.textSelection,
                )
            }
        }
        openPanel?.takeIf { !state.toolbarCollapsed }?.let { panel ->
            // Opens right below its toolbar button, kept inside the window.
            ToolPanel(
                panel = panel,
                tools = state.tools,
                onSelectColor = viewModel::selectColor,
                onSelectSize = viewModel::selectSize,
                onSelectEraserMode = viewModel::selectEraserMode,
                recentColors = state.recentColors,
                onPickCustomColor = viewModel::pickCustomColor,
                modifier = Modifier.padding(top = 4.dp).panelUnder(anchors[panel] ?: 0f),
            )
        }
        val anchor = selectionAnchor
        if (state.selection != null && anchor != null) {
            // Right under the selection (above it when there is no room), never under the hand far away.
            SelectionBar(
                recognizing = state.recognizing,
                onConvert = viewModel::convertSelection,
                onDelete = viewModel::deleteSelection,
                onCancel = viewModel::clearSelection,
                modifier = Modifier.below(anchor),
            )
        }
        state.erased?.let { notice ->
            UndoNotice(
                notice = notice,
                onUndo = viewModel::undoErase,
                onTimeout = viewModel::dismissErasedNotice,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
            )
        }
    }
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

/** Places a panel with its left edge at [leftPx] (the toolbar button), shifted left if it would leave the window. */
private fun Modifier.panelUnder(leftPx: Float) = layout { measurable, constraints ->
    val panel = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, panel.height) {
        panel.place(leftPx.roundToInt().coerceIn(0, (constraints.maxWidth - panel.width).coerceAtLeast(0)), 0)
    }
}
