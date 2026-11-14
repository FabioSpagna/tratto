package it.tratto.notes.feature.editor.tools

import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.canvas.InkAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolStateTest {

    @Test
    fun defaults_ballpointWithBlackInk_highlighterSemiTransparent() {
        val state = ToolState()
        assertEquals(EditorTool.Draw(ToolType.BALLPOINT), state.tool)
        assertEquals(InkPalette.BLACK, state.settingOf(ToolType.BALLPOINT).colorArgb)
        val alpha = state.settingOf(ToolType.HIGHLIGHTER).colorArgb ushr 24
        assertTrue("highlighter alpha ~35%, was $alpha", alpha in 0x50..0x60)
    }

    @Test
    fun withSizeIndex_isClampedToPresets() {
        val state = ToolState().withSizeIndex(ToolType.MARKER, 99).withSizeIndex(ToolType.FINELINER, -3)
        assertEquals(4, state.settingOf(ToolType.MARKER).sizeIndex)
        assertEquals(0, state.settingOf(ToolType.FINELINER).sizeIndex)
        assertEquals(BrushSizes.of(ToolType.MARKER).last(), state.sizeOf(ToolType.MARKER), 0f)
    }

    @Test
    fun everyToolHasFiveIncreasingSizes() {
        ToolType.entries.forEach { type ->
            val sizes = BrushSizes.of(type)
            assertEquals(5, sizes.size)
            for (i in 1 until sizes.size) assertTrue(sizes[i] > sizes[i - 1])
        }
    }

    @Test
    fun eraserRoundTrip_restoresPreviousDrawToolSettings() {
        val state = ToolState()
            .select(EditorTool.Draw(ToolType.MARKER))
            .withColor(ToolType.MARKER, 0xFF1F4FB5.toInt())
            .select(EditorTool.Eraser)
            .select(EditorTool.Eraser)
        assertEquals(ToolType.MARKER, state.drawType)
        assertEquals(0xFF1F4FB5.toInt(), state.settingOf(state.drawType).colorArgb)
    }

    @Test
    fun palette_namesAreUniqueAndCustomColorsHaveNone() {
        val all = InkPalette.inks + InkPalette.highlighters
        assertEquals(all.size, all.map { it.argb }.toSet().size)
        assertEquals(all.size, all.map { it.nameRes }.toSet().size)
        assertNull(InkPalette.nameOf(0xFF123456.toInt()))
        assertEquals(InkPalette.inks[2].nameRes, InkPalette.nameOf(InkPalette.inks[2].argb))
    }

    @Test
    fun displayColor_onlyBlackIsSwappedOnDarkPaper() {
        val light = 0xFFECE9E2.toInt()
        assertEquals(light, InkAdapter.displayColor(InkPalette.BLACK, darkPaper = true, darkInkArgb = light))
        assertEquals(InkPalette.BLACK, InkAdapter.displayColor(InkPalette.BLACK, darkPaper = false, darkInkArgb = light))
        val blue = InkPalette.inks[2].argb
        assertEquals(blue, InkAdapter.displayColor(blue, darkPaper = true, darkInkArgb = light))
    }
}
