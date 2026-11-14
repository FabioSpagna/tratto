package it.tratto.notes.feature.editor.tools

import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.document.EraserMode

/** What the stylus does: draw with a [ToolType] or erase. */
sealed interface EditorTool {
    data class Draw(val type: ToolType) : EditorTool
    data object Eraser : EditorTool

    /** Selects handwriting with a freehand loop (for conversion to text). */
    data object Lasso : EditorTool
}

/** Color and size preset remembered per drawing tool (docs/DESIGN.md: each tool remembers its own). */
data class ToolSetting(val colorArgb: Int, val sizeIndex: Int)

data class ToolState(
    val tool: EditorTool = EditorTool.Draw(ToolType.BALLPOINT),
    val settings: Map<ToolType, ToolSetting> = ToolType.entries.associateWith { defaultSetting(it) },
    val eraserMode: EraserMode = EraserMode.WHOLE_STROKE,
    private val lastDrawType: ToolType = ToolType.BALLPOINT,
) {
    /** The drawing tool shown as current in the color/size panels (the last one when the eraser is active). */
    val drawType: ToolType get() = (tool as? EditorTool.Draw)?.type ?: lastDrawType

    fun select(newTool: EditorTool) = copy(tool = newTool, lastDrawType = (newTool as? EditorTool.Draw)?.type ?: drawType)

    fun settingOf(type: ToolType): ToolSetting = settings.getValue(type)

    fun sizeOf(type: ToolType): Float = BrushSizes.of(type)[settingOf(type).sizeIndex]

    fun withColor(type: ToolType, argb: Int) = copy(settings = settings + (type to settingOf(type).copy(colorArgb = argb)))

    fun withSizeIndex(type: ToolType, index: Int) =
        copy(settings = settings + (type to settingOf(type).copy(sizeIndex = index.coerceIn(BrushSizes.of(type).indices))))

    companion object {
        private fun defaultSetting(type: ToolType) = when (type) {
            ToolType.HIGHLIGHTER -> ToolSetting(InkPalette.highlighters.first().argb, sizeIndex = 2)
            else -> ToolSetting(InkPalette.inks.first().argb, sizeIndex = 0)
        }
    }
}

/** Five size presets per tool, in page units (1 unit ≈ 0.21 mm). */
object BrushSizes {
    private val sizes = mapOf(
        ToolType.FINELINER to floatArrayOf(1.5f, 2.5f, 3.5f, 5f, 7f),
        ToolType.BALLPOINT to floatArrayOf(2f, 3f, 4.5f, 6.5f, 9f),
        ToolType.MARKER to floatArrayOf(8f, 12f, 16f, 24f, 32f),
        ToolType.HIGHLIGHTER to floatArrayOf(16f, 24f, 32f, 44f, 60f),
    )

    fun of(type: ToolType): FloatArray = sizes.getValue(type)
}
