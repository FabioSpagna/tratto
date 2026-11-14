package it.tratto.notes.feature.editor.tools

import it.tratto.notes.core.data.PenSetup
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.document.EraserMode

private const val ERASER_PREFIX = "ERASER:"

internal fun ToolState.toPenSetup() = PenSetup(
    selected = if (tool == EditorTool.Eraser) ERASER_PREFIX + drawType.name else drawType.name,
    eraserMode = eraserMode.name,
    colors = settings.mapValues { it.value.colorArgb },
    sizeIndexes = settings.mapValues { it.value.sizeIndex },
)

/** Restores the last pen setup on top of the defaults (unknown or missing values keep the default). */
internal fun ToolState.restoredFrom(setup: PenSetup): ToolState {
    val erasing = setup.selected.startsWith(ERASER_PREFIX)
    val drawType = ToolType.entries.firstOrNull { it.name == setup.selected.removePrefix(ERASER_PREFIX) } ?: drawType
    var state = copy(eraserMode = EraserMode.entries.firstOrNull { it.name == setup.eraserMode } ?: eraserMode)
        .select(EditorTool.Draw(drawType))
    setup.colors.forEach { (type, argb) -> state = state.withColor(type, argb) }
    setup.sizeIndexes.forEach { (type, index) -> state = state.withSizeIndex(type, index) }
    return if (erasing) state.select(EditorTool.Eraser) else state
}
