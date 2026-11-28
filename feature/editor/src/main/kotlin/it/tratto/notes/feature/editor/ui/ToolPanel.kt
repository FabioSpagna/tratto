package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.R
import it.tratto.notes.feature.editor.document.EraserMode
import it.tratto.notes.feature.editor.tools.BrushSizes
import it.tratto.notes.feature.editor.tools.InkPalette
import it.tratto.notes.feature.editor.tools.ToolState

/** Panel opened beside the toolbar: a paperAlt box with a hairline border (docs/DESIGN.md). */
@Composable
internal fun ToolPanel(
    panel: ToolbarPanel,
    tools: ToolState,
    onSelectColor: (ToolType, Int) -> Unit,
    onSelectSize: (ToolType, Int) -> Unit,
    onSelectEraserMode: (EraserMode) -> Unit,
    modifier: Modifier = Modifier,
    recentColors: List<Int> = emptyList(),
    onPickCustomColor: (ToolType, Int) -> Unit = onSelectColor,
) {
    val colors = TrattoTheme.colors
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        when (panel) {
            ToolbarPanel.COLOR -> ColorPanel(tools, recentColors, onSelectColor, onPickCustomColor)
            ToolbarPanel.SIZE -> SizePanel(tools, onSelectSize)
            ToolbarPanel.ERASER -> EraserPanel(tools.eraserMode, onSelectEraserMode)
        }
    }
}

/** The curated palette, the colors picked freely last ("Recent") and "Other color…" with the free picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPanel(tools: ToolState, recent: List<Int>, onSelectColor: (ToolType, Int) -> Unit, onPickCustom: (ToolType, Int) -> Unit) {
    val type = tools.drawType
    val current = tools.settingOf(type).colorArgb
    val palette = if (type == ToolType.HIGHLIGHTER) InkPalette.highlighters else InkPalette.inks
    var picking by rememberSaveable { mutableStateOf(false) }
    val colors = TrattoTheme.colors
    if (picking) {
        ColorPicker(current or 0xFF000000.toInt(), onPick = { argb ->
            picking = false
            onPickCustom(type, if (type == ToolType.HIGHLIGHTER) InkPalette.asHighlighter(argb) else argb)
        }, onCancel = { picking = false })
        return
    }
    Column(Modifier.width((48 * 4).dp)) {
        FlowRow(Modifier.selectableGroup(), maxItemsInEachRow = 4) {
            palette.forEach { color ->
                Swatch(color.argb, stringResource(color.nameRes), selected = color.argb == current) {
                    onSelectColor(type, color.argb)
                }
            }
        }
        val recentForTool = recent.map { if (type == ToolType.HIGHLIGHTER) InkPalette.asHighlighter(it) else it }.distinct()
        if (recentForTool.isNotEmpty()) {
            Text(stringResource(R.string.color_recent), style = MaterialTheme.typography.labelMedium, color = colors.inkMuted, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
            FlowRow(Modifier.selectableGroup(), maxItemsInEachRow = 4) {
                recentForTool.forEach { argb ->
                    Swatch(argb, "#" + Integer.toHexString(argb and 0xFFFFFF).padStart(6, '0'), selected = argb == current) { onSelectColor(type, argb) }
                }
            }
        }
        TextButton(onClick = { picking = true }) { Text(stringResource(R.string.color_other), color = colors.ink) }
    }
}

@Composable
private fun Swatch(argb: Int, name: String, selected: Boolean, onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    Box(
        modifier = Modifier
            .size(48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .border(2.dp, if (selected) colors.ink else Color.Transparent, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(swatchColor(argb)),
        )
    }
}

@Composable
private fun SizePanel(tools: ToolState, onSelectSize: (ToolType, Int) -> Unit) {
    val type = tools.drawType
    val current = tools.settingOf(type).sizeIndex
    val count = BrushSizes.of(type).size
    val colors = TrattoTheme.colors
    Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { index ->
            val label = stringResource(R.string.size_preset, index + 1, count)
            val selected = index == current
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelectSize(type, index) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(if (selected) colors.ink else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(sizeDotDp(index)).clip(CircleShape).background(if (selected) colors.paper else colors.ink))
                }
            }
        }
    }
}

@Composable
private fun EraserPanel(mode: EraserMode, onSelect: (EraserMode) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        EraserOption(stringResource(R.string.eraser_whole_stroke), mode == EraserMode.WHOLE_STROKE) {
            onSelect(EraserMode.WHOLE_STROKE)
        }
        EraserOption(stringResource(R.string.eraser_partial), mode == EraserMode.PARTIAL) { onSelect(EraserMode.PARTIAL) }
        EraserOption(stringResource(R.string.eraser_word), mode == EraserMode.WORD) { onSelect(EraserMode.WORD) }
        EraserOption(stringResource(R.string.eraser_area), mode == EraserMode.AREA) { onSelect(EraserMode.AREA) }
    }
}

@Composable
private fun EraserOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    Row(
        modifier = Modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            modifier = Modifier.size(48.dp),
            colors = RadioButtonDefaults.colors(selectedColor = colors.ink, unselectedColor = colors.inkMuted),
        )
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
