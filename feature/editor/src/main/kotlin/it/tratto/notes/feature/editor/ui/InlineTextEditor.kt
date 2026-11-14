package it.tratto.notes.feature.editor.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.feature.editor.R
import it.tratto.notes.feature.editor.canvas.TextBoxScreen
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val Inter = FontFamily(Font(it.tratto.notes.core.designsystem.R.font.inter_variable))

/**
 * WYSIWYG editing: a text field laid exactly over the text box (same font, size and width at the current zoom),
 * with a slim bar above it. Done/tap elsewhere saves; an empty text deletes the box.
 */
@Composable
internal fun InlineTextEditor(
    box: TextBox,
    screen: TextBoxScreen,
    inkColor: Color,
    text: String,
    onTextChange: (String) -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = TrattoTheme.colors
    val density = LocalDensity.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(box.id) { focus.requestFocus() }

    val fontSizeSp = with(density) { (box.fontSize * screen.scale).toSp() }
    val barHeightPx = with(density) { 56.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .offset { IntOffset(screen.left.roundToInt(), (screen.top - barHeightPx).roundToInt().coerceAtLeast(0)) }
                .clip(RoundedCornerShape(8.dp))
                .background(colors.paperAlt)
                .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp),
        ) {
            TextButton(onClick = onDone) { Text(stringResource(R.string.text_done), color = colors.ink) }
            TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Tratto", text))) } }) {
                Text(stringResource(R.string.conversion_copy), color = colors.ink)
            }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.textbox_delete), color = colors.danger) }
        }
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            textStyle = TextStyle(color = inkColor, fontSize = fontSizeSp, fontFamily = Inter, lineHeight = 1.15.em),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier
                .offset { IntOffset(screen.left.roundToInt(), screen.top.roundToInt()) }
                .width(with(density) { screen.width.toDp() })
                .border(1.dp, colors.accent.copy(alpha = 0.5f))
                .focusRequester(focus),
        )
    }
}