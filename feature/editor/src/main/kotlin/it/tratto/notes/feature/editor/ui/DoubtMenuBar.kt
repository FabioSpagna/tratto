package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.editor.DoubtMenu
import it.tratto.notes.feature.editor.R
import kotlin.math.roundToInt

/**
 * One slim bar under a word (docs/DESIGN.md: paperAlt, hairline border, no shadow): the other readings and
 * suggestions first (one tap replaces the word), then "OK" (an underlined word is right), "Edit" (the text opens with
 * the word selected) and "Back to ink" (brings the handwriting back).
 */
@Composable
internal fun DoubtMenuBar(
    menu: DoubtMenu,
    anchor: Offset,
    onChoose: (String) -> Unit,
    onKeep: () -> Unit,
    onEdit: () -> Unit,
    onRestore: () -> Unit,
) {
    val colors = TrattoTheme.colors
    Row(
        Modifier
            .below(anchor)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        menu.alternatives.forEach { alternative ->
            TextButton(onClick = { onChoose(alternative) }) {
                Text(alternative, color = colors.ink, fontWeight = FontWeight.Medium)
            }
        }
        if (menu.alternatives.isNotEmpty()) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(24.dp).background(colors.hairline))
        if (menu.doubtful) TextButton(onClick = onKeep) { Text(stringResource(R.string.doubt_keep), color = colors.inkMuted) }
        TextButton(onClick = onEdit) { Text(stringResource(R.string.doubt_edit), color = colors.inkMuted) }
        if (menu.canRestore) {
            TextButton(onClick = onRestore) { Text(stringResource(R.string.doubt_handwriting), color = colors.inkMuted) }
        }
    }
}

/** Places the bar just below [anchor] (view px), kept inside the window. */
private fun Modifier.below(anchor: Offset) = layout { measurable, constraints ->
    val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val gap = 8.dp.roundToPx()
    val x = anchor.x.roundToInt().coerceIn(0, (constraints.maxWidth - bar.width).coerceAtLeast(0))
    val fitsBelow = anchor.y + gap + bar.height <= constraints.maxHeight
    val y = if (fitsBelow) anchor.y.roundToInt() + gap else (anchor.y.roundToInt() - bar.height - gap * 6).coerceAtLeast(0)
    layout(constraints.maxWidth, constraints.maxHeight) { bar.place(x, y) }
}
