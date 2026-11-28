package it.tratto.notes.feature.editor.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.DarkTrattoColors
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.R
import it.tratto.notes.feature.editor.canvas.InkAdapter
import it.tratto.notes.feature.editor.tools.EditorTool
import it.tratto.notes.feature.editor.tools.InkPalette
import it.tratto.notes.feature.editor.tools.ToolState

enum class ToolbarPanel { COLOR, SIZE, ERASER }

private val drawTools = listOf(
    ToolType.FINELINER to R.string.tool_fineliner,
    ToolType.BALLPOINT to R.string.tool_ballpoint,
    ToolType.MARKER to R.string.tool_marker,
    ToolType.HIGHLIGHTER to R.string.tool_highlighter,
)

/**
 * Horizontal toolbar in the top bar (docs/DESIGN.md → Editor): pens drawn in their own ink color, eraser, lasso,
 * current color and thickness, undo/redo, collapse. Reports each panel button's x so its panel opens below it.
 */
@Composable
internal fun EditorToolbar(
    tools: ToolState,
    canUndo: Boolean,
    canRedo: Boolean,
    openPanel: ToolbarPanel?,
    onSelectTool: (EditorTool) -> Unit,
    onTogglePanel: (ToolbarPanel) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCollapse: () -> Unit,
    onAnchor: (ToolbarPanel, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = TrattoTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        drawTools.forEach { (type, label) ->
            ToolSlot(label = stringResource(label), selected = tools.tool == EditorTool.Draw(type), onClick = { onSelectTool(EditorTool.Draw(type)) }) {
                PenIcon(type, swatchColor(tools.settingOf(type).colorArgb), outline = colors.ink.copy(alpha = 0.55f), modifier = Modifier.size(34.dp))
            }
        }
        ToolSlot(
            label = stringResource(R.string.tool_eraser),
            selected = tools.tool == EditorTool.Eraser,
            onClick = { onSelectTool(EditorTool.Eraser) },
            modifier = Modifier.anchor(ToolbarPanel.ERASER, onAnchor),
        ) { LineIcon(R.drawable.ic_tool_eraser) }
        ToolSlot(
            label = stringResource(R.string.tool_lasso),
            selected = tools.tool == EditorTool.Lasso,
            onClick = { onSelectTool(EditorTool.Lasso) },
        ) { LineIcon(R.drawable.ic_tool_lasso) }
        ToolbarDivider()
        ColorButton(tools, selected = openPanel == ToolbarPanel.COLOR, onClick = { onTogglePanel(ToolbarPanel.COLOR) }, modifier = Modifier.anchor(ToolbarPanel.COLOR, onAnchor))
        SizeButton(tools, selected = openPanel == ToolbarPanel.SIZE, onClick = { onTogglePanel(ToolbarPanel.SIZE) }, modifier = Modifier.anchor(ToolbarPanel.SIZE, onAnchor))
        ToolbarDivider()
        ActionButton(R.drawable.ic_undo, stringResource(R.string.action_undo), enabled = canUndo, onClick = onUndo)
        ActionButton(R.drawable.ic_redo, stringResource(R.string.action_redo), enabled = canRedo, onClick = onRedo)
        ActionButton(R.drawable.ic_chevron_left, stringResource(R.string.action_collapse_toolbar), onClick = onCollapse)
    }
}

/** What remains of the toolbar when collapsed: one button. */
@Composable
internal fun ExpandToolbarButton(onClick: () -> Unit) {
    ActionButton(R.drawable.ic_chevron_right, stringResource(R.string.action_expand_toolbar), onClick = onClick)
}

/** Active tool = soft rounded square behind it and a short ink bar below (the pen keeps its colors). */
@Composable
private fun ToolSlot(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = TrattoTheme.colors
    Box(
        modifier = modifier
            .size(48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) colors.hairline.copy(alpha = 0.7f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { content() }
        if (selected) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp).size(width = 18.dp, height = 2.dp).background(colors.ink, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
private fun LineIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null, tint = TrattoTheme.colors.ink)
}

@Composable
private fun ActionButton(@DrawableRes icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = label, tint = if (enabled) colors.ink else colors.hairline)
    }
}

@Composable
private fun ColorButton(tools: ToolState, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val argb = tools.settingOf(tools.drawType).colorArgb
    val name = InkPalette.nameOf(argb)?.let { stringResource(it) } ?: stringResource(R.string.color_custom)
    val description = stringResource(R.string.action_color, name)
    val colors = TrattoTheme.colors
    Box(
        modifier = modifier
            .size(48.dp)
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(swatchColor(argb))
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.ink else colors.hairline, CircleShape),
        )
    }
}

@Composable
private fun SizeButton(tools: ToolState, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val index = tools.settingOf(tools.drawType).sizeIndex
    val colors = TrattoTheme.colors
    val label = stringResource(R.string.action_size)
    Box(
        modifier = modifier
            .size(48.dp)
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(sizeDotDp(index)).clip(CircleShape).background(swatchColor(tools.settingOf(tools.drawType).colorArgb)))
    }
}

@Composable
private fun ToolbarDivider() {
    VerticalDivider(modifier = Modifier.height(28.dp).padding(horizontal = 6.dp), thickness = 1.dp, color = TrattoTheme.colors.hairline)
}

/** True when the sheet is "carta notte": it can differ from the UI theme (the paper setting colors only the sheet). */
internal val LocalDarkSheet = staticCompositionLocalOf { false }

/**
 * Swatch fill as the ink looks on the sheet (not on the UI): opaque (highlighters shown at full strength) and
 * black shown as the light ink token only on a dark sheet, like the strokes on the page.
 */
@Composable
internal fun swatchColor(argb: Int): Color {
    val darkSheet = LocalDarkSheet.current
    return Color(InkAdapter.displayColor(argb, darkSheet, DarkTrattoColors.ink.toArgb())).copy(alpha = 1f)
}

/** Reports the button's left edge in the window, so its panel opens right below it. */
private fun Modifier.anchor(panel: ToolbarPanel, onAnchor: (ToolbarPanel, Float) -> Unit) =
    onGloballyPositioned { onAnchor(panel, it.positionInRoot().x) }

/** Visual size of the thickness dot for preset [index] (0..4). */
internal fun sizeDotDp(index: Int) = (4 + index * 4).dp
