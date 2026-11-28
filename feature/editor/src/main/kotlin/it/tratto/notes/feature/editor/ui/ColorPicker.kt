package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.editor.R
import java.util.Locale

/**
 * Free ink color: a saturation/brightness square, a hue bar and the hex code (docs/DESIGN.md: HSV wheel + hex).
 * Colors appear only here, in the ink itself; the frame stays monochrome.
 */
@Composable
internal fun ColorPicker(initialArgb: Int, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val colors = TrattoTheme.colors
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initialArgb, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    var hex by remember(argb) { mutableStateOf(hexOf(argb)) }
    val pickerLabel = stringResource(R.string.color_picker_area)
    val hueLabel = stringResource(R.string.color_picker_hue)
    val hexLabel = stringResource(R.string.color_picker_hex)
    Column(Modifier.width(PICKER_WIDTH), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(PICKER_WIDTH * 0.66f)
                .clip(RoundedCornerShape(4.dp))
                .semantics { contentDescription = pickerLabel }
                .pointerInput(Unit) {
                    fun pick(o: Offset) {
                        saturation = (o.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (o.y / size.height).coerceIn(0f, 1f)
                    }
                    detectTapGestures(onPress = { pick(it) })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        saturation = (change.position.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                    }
                },
        ) {
            val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val mark = Offset(saturation * size.width, (1f - value) * size.height)
            drawCircle(Color.White, 9.dp.toPx(), mark, style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black, 11.dp.toPx(), mark, style = Stroke(1.dp.toPx()))
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(4.dp))
                .semantics { contentDescription = hueLabel }
                .pointerInput(Unit) { detectTapGestures(onPress = { hue = 360f * (it.x / size.width).coerceIn(0f, 1f) }) }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ -> hue = 360f * (change.position.x / size.width).coerceIn(0f, 0.999f) }
                },
        ) {
            drawRect(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
            val x = hue / 360f * size.width
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
            drawLine(Color.Black, Offset(x + 2.dp.toPx(), 0f), Offset(x + 2.dp.toPx(), size.height), 1.dp.toPx())
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)).background(Color(argb)).border(1.dp, colors.hairline, RoundedCornerShape(4.dp)))
            Text("#", style = MaterialTheme.typography.bodyLarge, color = colors.inkMuted)
            BasicTextField(
                value = hex,
                onValueChange = { typed ->
                    hex = typed.filter { it.isLetterOrDigit() }.take(6).uppercase(Locale.ROOT)
                    parseHex(hex)?.let { parsed ->
                        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(parsed, it) }
                        hue = hsv[0]
                        saturation = hsv[1]
                        value = hsv[2]
                    }
                },
                singleLine = true,
                textStyle = TextStyle(color = colors.ink, fontSize = MaterialTheme.typography.bodyLarge.fontSize),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.width(88.dp).border(1.dp, colors.hairline, RoundedCornerShape(4.dp)).semantics {
                    contentDescription = hexLabel
                },
            )
            Box(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = colors.inkMuted) }
            TextButton(onClick = { onPick(Color(argb).copy(alpha = 1f).toArgb()) }) { Text(stringResource(R.string.color_picker_use), color = colors.ink) }
        }
    }
}

private val PICKER_WIDTH = (48 * 6).dp

private fun hexOf(argb: Int) = String.format(Locale.ROOT, "%06X", argb and 0xFFFFFF)

/** RRGGBB (six hex digits) as an opaque color, or null. */
internal fun parseHex(text: String): Int? =
    text.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { 0xFF000000.toInt() or it }
