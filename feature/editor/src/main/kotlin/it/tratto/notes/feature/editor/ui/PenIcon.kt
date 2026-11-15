package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.Composable
import it.tratto.notes.core.model.ToolType

/**
 * Stylized pen drawn in its ink color, with some volume (a light side and a shaded side) so each tool reads at a
 * glance: fineliner, ballpoint, marker, highlighter. Drawn on a 24-unit grid, tilted like a pen in the hand.
 */
@Composable
internal fun PenIcon(type: ToolType, ink: Color, outline: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        scale(size.minDimension / GRID, pivot = Offset.Zero) {
            rotate(TILT, pivot = Offset(GRID / 2, GRID / 2)) {
                when (type) {
                    ToolType.FINELINER -> fineliner(ink, outline)
                    ToolType.BALLPOINT -> ballpoint(ink, outline)
                    ToolType.MARKER -> marker(ink, outline)
                    ToolType.HIGHLIGHTER -> highlighter(ink, outline)
                }
            }
        }
    }
}

private fun DrawScope.fineliner(ink: Color, outline: Color) {
    body(left = 10f, right = 14f, top = 2f, bottom = 16f, fill = BODY_LIGHT, outline = outline)
    band(10f, 14f, 2f, 6.5f, ink, outline)
    cone(10.5f, 13.5f, 16f, 19f, METAL, outline)
    tip(11.6f, 12.4f, 19f, 22f, ink)
}

private fun DrawScope.ballpoint(ink: Color, outline: Color) {
    body(left = 10.2f, right = 13.8f, top = 1.5f, bottom = 16.5f, fill = ink, outline = outline)
    band(10.2f, 13.8f, 6f, 7.2f, BODY_LIGHT, outline)
    clip(13.8f, 2.5f, 9f, outline)
    cone(10.2f, 13.8f, 16.5f, 20f, METAL, outline)
    tip(11.7f, 12.3f, 20f, 21.6f, ink)
}

private fun DrawScope.marker(ink: Color, outline: Color) {
    body(left = 8.5f, right = 15.5f, top = 2f, bottom = 15.5f, fill = BODY_LIGHT, outline = outline)
    band(8.5f, 15.5f, 2f, 7f, ink, outline)
    cone(9.2f, 14.8f, 15.5f, 18f, BODY_DARK, outline)
    chisel(10.2f, 13.8f, 18f, 21.5f, ink, outline)
}

private fun DrawScope.highlighter(ink: Color, outline: Color) {
    body(left = 7.5f, right = 16.5f, top = 2f, bottom = 15f, fill = ink, outline = outline)
    band(7.5f, 16.5f, 12f, 15f, BODY_DARK, outline)
    cone(8.5f, 15.5f, 15f, 17.5f, BODY_LIGHT, outline)
    chisel(9.2f, 14.8f, 17.5f, 21.5f, ink, outline)
}

/** Barrel with a light stripe on the left and a shaded right side: flat colors, but with volume. */
private fun DrawScope.body(left: Float, right: Float, top: Float, bottom: Float, fill: Color, outline: Color) {
    val w = right - left
    drawRoundRect(fill, Offset(left, top), Size(w, bottom - top), CornerRadius(1.2f))
    drawRoundRect(
        Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.45f), 0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f), startX = left, endX = right),
        Offset(left, top), Size(w, bottom - top), CornerRadius(1.2f),
    )
    drawRoundRect(outline, Offset(left, top), Size(w, bottom - top), CornerRadius(1.2f), style = Stroke(OUTLINE))
}

private fun DrawScope.band(left: Float, right: Float, top: Float, bottom: Float, fill: Color, outline: Color) {
    drawRect(fill, Offset(left, top), Size(right - left, bottom - top))
    drawRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.35f), 0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.2f), startX = left, endX = right), Offset(left, top), Size(right - left, bottom - top))
    drawRect(outline, Offset(left, top), Size(right - left, bottom - top), style = Stroke(OUTLINE))
}

private fun DrawScope.cone(left: Float, right: Float, top: Float, bottom: Float, fill: Color, outline: Color) {
    val mid = (left + right) / 2
    val narrow = (right - left) * 0.22f
    val path = Path().apply {
        moveTo(left, top); lineTo(right, top); lineTo(mid + narrow, bottom); lineTo(mid - narrow, bottom); close()
    }
    drawPath(path, fill)
    drawPath(path, Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.4f), 1f to Color.Black.copy(alpha = 0.25f), startX = left, endX = right))
    drawPath(path, outline, style = Stroke(OUTLINE))
}

private fun DrawScope.tip(left: Float, right: Float, top: Float, bottom: Float, ink: Color) {
    drawRoundRect(ink, Offset(left, top), Size(right - left, bottom - top), CornerRadius(0.4f))
}

/** Slanted felt tip of markers and highlighters. */
private fun DrawScope.chisel(left: Float, right: Float, top: Float, bottom: Float, ink: Color, outline: Color) {
    val path = Path().apply {
        moveTo(left, top); lineTo(right, top); lineTo(right, bottom - 2.2f); lineTo(left, bottom); close()
    }
    drawPath(path, ink)
    drawPath(path, outline, style = Stroke(OUTLINE))
}

private fun DrawScope.clip(x: Float, top: Float, bottom: Float, outline: Color) {
    drawRoundRect(METAL, Offset(x - 0.3f, top), Size(1.3f, bottom - top), CornerRadius(0.6f))
    drawRoundRect(outline, Offset(x - 0.3f, top), Size(1.3f, bottom - top), CornerRadius(0.6f), style = Stroke(OUTLINE))
}

private const val GRID = 24f
private const val TILT = 40f
private const val OUTLINE = 0.7f
private val BODY_LIGHT = Color(0xFFF2EFE8)
private val BODY_DARK = Color(0xFF55524C)
private val METAL = Color(0xFFB9B6AF)
