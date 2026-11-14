package it.tratto.notes.feature.editor.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import it.tratto.notes.feature.editor.canvas.InkAdapter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.R
import it.tratto.notes.feature.editor.tools.EditorTool
import it.tratto.notes.feature.editor.tools.InkPalette
import it.tratto.notes.feature.editor.tools.ToolState

enum class ToolbarPanel { COLOR, SIZE, ERASER }

private val drawTools = listOf(
    ToolType.FINELINER to (R.drawable.ic_tool_fineliner to R.string.tool_fineliner),
    ToolType.BALLPOINT to (R.drawable.ic_tool_ballpoint to R.string.tool_ballpoint),
    ToolType.MARKER to (R.drawable.ic_tool_marker to R.string.tool_marker),
    ToolType.HIGHLIGHTER to (R.drawable.ic_tool_highlighter to R.string.tool_highlighter),
)

/** Slim vertical toolbar (docs/DESIGN.md → Editor): tools, current color and thickness, undo/redo, collapse. */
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
) {
    val colors = TrattoTheme.colors
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        drawTools.forEach { (type, res) ->
            ToolButton(
                icon = res.first,
                label = stringResource(res.second),
                selected = tools.tool == EditorTool.Draw(type),
                onClick = { onSelectTool(EditorTool.Draw(type)) },
            )
        }
        ToolButton(
            icon = R.drawable.ic_tool_eraser,
            label = stringResource(R.string.tool_eraser),
            selected = tools.tool == EditorTool.Eraser,
            onClick = { onSelectTool(EditorTool.Eraser) },
            modifier = Modifier.anchor(ToolbarPanel.ERASER, onAnchor),
        )
        ToolButton(
            icon = R.drawable.ic_tool_lasso,
            label = stringResource(R.string.tool_lasso),
            selected = tools.tool == EditorTool.Lasso,
            onClick = { onSelectTool(EditorTool.Lasso) },
        )
        ToolbarDivider()
        ColorButton(tools, selected = openPanel == ToolbarPanel.COLOR, onClick = { onTogglePanel(ToolbarPanel.COLOR) }, modifier = Modifier.anchor(ToolbarPanel.COLOR, onAnchor))
        SizeButton(tools, selected = openPanel == ToolbarPanel.SIZE, onClick = { onTogglePanel(ToolbarPanel.SIZE) }, modifier = Modifier.anchor(ToolbarPanel.SIZE, onAnchor))
        ToolbarDivider()
        ActionButton(R.drawable.ic_undo, stringResource(R.string.action_undo), enabled = canUndo, onClick = onUndo)
        ActionButton(R.drawable.ic_redo, stringResource(R.string.action_redo), enabled = canRedo, onClick = onRedo)
        ToolbarDivider()
        ActionButton(R.drawable.ic_chevron_left, stringResource(R.string.action_collapse_toolbar), onClick = onCollapse)
    }
}

/** What remains of the toolbar when collapsed: one button in the corner. */
@Composable
internal fun ExpandToolbarButton(onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp)),
    ) {
        ActionButton(R.drawable.ic_chevron_right, stringResource(R.string.action_expand_toolbar), onClick = onClick)
    }
}

/** Active state = small ink square with paper icon (inversion), never a color. */
@Composable
private fun ToolButton(@DrawableRes icon: Int, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
                .size(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.ink else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = if (selected) colors.paper else colors.ink)
        }
    }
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
                .size(24.dp)
                .clip(CircleShape)
                .background(swatchColor(argb))
                .border(1.dp, colors.hairline, CircleShape),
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
        Box(Modifier.size(sizeDotDp(index)).clip(CircleShape).background(colors.ink))
    }
}

@Composable
private fun ToolbarDivider() {
    HorizontalDivider(
        modifier = Modifier.width(32.dp).padding(vertical = 4.dp),
        thickness = 1.dp,
        color = TrattoTheme.colors.hairline,
    )
}

/**
 * Swatch fill as the ink looks on the current paper: opaque (highlighters shown at full strength) and black shown
 * as the light ink token on "carta notte", like the strokes on the page.
 */
@Composable
internal fun swatchColor(argb: Int): Color {
    val colors = TrattoTheme.colors
    val darkPaper = colors.paper.luminance() < 0.5f
    return Color(InkAdapter.displayColor(argb, darkPaper, colors.ink.toArgb())).copy(alpha = 1f)
}

/** Reports the button's top within the toolbar, so its panel opens right beside it. */
private fun Modifier.anchor(panel: ToolbarPanel, onAnchor: (ToolbarPanel, Float) -> Unit) =
    onGloballyPositioned { onAnchor(panel, it.positionInParent().y) }

/** Visual size of the thickness dot for preset [index] (0..4). */
internal fun sizeDotDp(index: Int) = (4 + index * 4).dp
