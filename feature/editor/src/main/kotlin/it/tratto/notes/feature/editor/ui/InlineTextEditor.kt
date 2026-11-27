package it.tratto.notes.feature.editor.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.export.TextBoxTypesetter
import androidx.compose.ui.text.style.LineHeightStyle
import it.tratto.notes.core.model.Ruling
import it.tratto.notes.core.model.Markdown
import it.tratto.notes.core.model.MdStyle
import it.tratto.notes.core.model.TextBox
import it.tratto.notes.feature.editor.R
import it.tratto.notes.feature.editor.canvas.TextBoxScreen
import it.tratto.notes.feature.editor.text.MarkdownEditing
import it.tratto.notes.feature.editor.text.TextEdit
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private fun interWeight(weight: FontWeight) = Font(
    resId = it.tratto.notes.core.designsystem.R.font.inter_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

private val Inter = FontFamily(
    interWeight(FontWeight.Normal),
    interWeight(FontWeight(TextBoxTypesetter.HEADING_WEIGHT)),
    interWeight(FontWeight(TextBoxTypesetter.BOLD_WEIGHT)),
)

/**
 * WYSIWYG editing of a text box's markdown, laid exactly over it (same font, size and width at the current zoom):
 * styles show while typing and the markers stay visible but faint. A slim bar above formats the text; dragging
 * the pen selects text (the pen never writes into the field). Done/tap elsewhere saves; empty text deletes the box.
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
    selection: IntRange? = null,
) {
    val colors = TrattoTheme.colors
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val initial = selection?.let { TextRange(it.first, it.last + 1) } ?: TextRange(text.length)
    var value by remember { mutableStateOf(TextFieldValue(text, initial)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(box.id) { focus.requestFocus() }

    fun update(next: TextFieldValue) {
        value = next
        if (next.text != text) onTextChange(next.text)
    }
    fun format(command: (TextEdit) -> TextEdit) {
        val result = command(TextEdit(value.text, value.selection.min, value.selection.max))
        update(TextFieldValue(result.text, TextRange(result.start, result.end)))
    }

    val fontSizeSp = with(density) { (box.fontSize * screen.scale).toSp() }
    val rowSp = with(density) { (Ruling.SPACING * screen.scale).toSp() }
    val barHeightPx = with(density) { BAR_HEIGHT.toPx() }
    val transformation = remember(inkColor, rowSp) { MarkdownTransformation(inkColor.copy(alpha = MARKER_ALPHA), rowSp) }
    Box(Modifier.fillMaxSize()) {
        FormatBar(
            text = value.text,
            onFormat = ::format,
            onDone = onDone,
            onDelete = onDelete,
            modifier = Modifier.offset { IntOffset(screen.left.roundToInt(), (screen.top - barHeightPx).roundToInt().coerceAtLeast(0)) },
        )
        BasicTextField(
            value = value,
            onValueChange = ::update,
            textStyle = TextStyle(
                color = inkColor,
                fontSize = fontSizeSp,
                fontFamily = Inter,
                lineHeight = rowSp,
                lineHeightStyle = ROW_STYLE,
            ),
            visualTransformation = transformation,
            onTextLayout = { layout = it },
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier
                .offset { IntOffset(screen.left.roundToInt(), screen.top.roundToInt()) }
                .width(with(density) { screen.width.toDp() })
                .border(1.dp, colors.accent.copy(alpha = 0.5f))
                .penSelection({ layout }) { start, end -> update(value.copy(selection = TextRange(start, end))) }
                .focusRequester(focus),
        )
    }
}

@Composable
private fun FormatBar(text: String, onFormat: ((TextEdit) -> TextEdit) -> Unit, onDone: () -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    val colors = TrattoTheme.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(
        modifier
            .height(BAR_HEIGHT)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDone) { Text(stringResource(R.string.text_done), color = colors.ink) }
        VerticalDivider(Modifier.height(24.dp), color = colors.hairline)
        FormatButton("B", stringResource(R.string.format_bold), SpanStyle(fontWeight = FontWeight.Bold)) { onFormat { MarkdownEditing.toggleInline(it, "**") } }
        FormatButton("I", stringResource(R.string.format_italic), SpanStyle(fontStyle = FontStyle.Italic)) { onFormat { MarkdownEditing.toggleInline(it, "*") } }
        FormatButton("H1", stringResource(R.string.format_heading1), SpanStyle(fontWeight = FontWeight.Medium)) { onFormat { MarkdownEditing.toggleBlock(it, "# ") } }
        FormatButton("H2", stringResource(R.string.format_heading2), SpanStyle(fontWeight = FontWeight.Medium)) { onFormat { MarkdownEditing.toggleBlock(it, "## ") } }
        FormatButton("•", stringResource(R.string.format_bullets), SpanStyle()) { onFormat { MarkdownEditing.toggleBlock(it, "- ") } }
        VerticalDivider(Modifier.height(24.dp), color = colors.hairline)
        TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Tratto", Markdown.plain(text)))) } }) {
            Text(stringResource(R.string.conversion_copy), color = colors.ink)
        }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.textbox_delete), color = colors.danger) }
    }
}

@Composable
private fun FormatButton(symbol: String, label: String, style: SpanStyle, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Text(AnnotatedString(symbol, style), color = TrattoTheme.colors.ink)
    }
}

/**
 * Pen drag = text selection; a pen tap places the cursor. Handled before the text field so the stylus never
 * starts handwriting input in it. Fingers keep the normal text field behavior.
 */
private fun Modifier.penSelection(layout: () -> TextLayoutResult?, onSelect: (Int, Int) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.type != PointerType.Stylus) return@awaitEachGesture
        val textLayout = layout() ?: return@awaitEachGesture
        val anchor = textLayout.getOffsetForPosition(down.position)
        down.consume()
        onSelect(anchor, anchor)
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            change.consume()
            val offset = textLayout.getOffsetForPosition(change.position)
            onSelect(minOf(anchor, offset), maxOf(anchor, offset))
        }
    }
}

/**
 * Live markdown styling with the same offsets as the source: bold, italic and headings applied, markers faint,
 * "- " bullets drawn as "•". Heading lines get their own (taller) line height, like on the page.
 */
private class MarkdownTransformation(private val markerColor: Color, private val row: TextUnit) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val source = text.text
        val styled = buildAnnotatedString {
            append(Markdown.editingText(source))
            Markdown.spans(source).forEach { span ->
                when (span.style) {
                    MdStyle.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight(TextBoxTypesetter.BOLD_WEIGHT)), span.start, span.end)
                    MdStyle.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), span.start, span.end)
                    MdStyle.HEADING1, MdStyle.HEADING2 -> {
                        val scale = TextBoxTypesetter.headingScale(span.style)
                        addStyle(SpanStyle(fontSize = scale.em, fontWeight = FontWeight(TextBoxTypesetter.HEADING_WEIGHT)), span.start, span.end)
                        val rows = if (span.style == MdStyle.HEADING1) 2 else 1
                        addStyle(ParagraphStyle(lineHeight = (row.value * rows).sp, lineHeightStyle = ROW_STYLE), span.start, span.end)
                    }
                    MdStyle.MARKUP -> addStyle(SpanStyle(color = markerColor), span.start, span.end)
                    MdStyle.BULLET -> Unit
                }
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is MarkdownTransformation && other.markerColor == markerColor && other.row == row

    override fun hashCode() = 31 * markerColor.hashCode() + row.hashCode()
}

private val BAR_HEIGHT = 56.dp
private const val MARKER_ALPHA = 0.35f

/** Rows as on the page: one ruling tall, baseline near the bottom (on the ruled line), see [Ruling]. */
private val ROW_STYLE = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None)
