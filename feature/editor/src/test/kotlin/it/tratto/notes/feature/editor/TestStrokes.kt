package it.tratto.notes.feature.editor

import it.tratto.notes.core.model.PageId
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokeId
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType

/** Horizontal line on [pageId] from (x0, y) to (x1, y), sampled every 10 units. */
fun line(pageId: PageId, x0: Float, x1: Float, y: Float, tool: ToolType = ToolType.BALLPOINT, size: Float = 2f, z: Double = 0.0): Stroke {
    val n = ((x1 - x0) / 10f).toInt() + 1
    return Stroke(
        id = StrokeId.new(),
        pageId = pageId,
        tool = tool,
        colorArgb = 0xFF1A1A1A.toInt(),
        size = size,
        points = StrokePoints(
            xs = FloatArray(n) { x0 + it * 10f },
            ys = FloatArray(n) { y },
            timesMillis = LongArray(n) { it * 8L },
            pressures = FloatArray(n) { 0.5f },
        ),
        createdAtMillis = 0L,
        z = z,
    )
}
