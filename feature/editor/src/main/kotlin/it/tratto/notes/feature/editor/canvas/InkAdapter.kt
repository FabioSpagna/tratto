package it.tratto.notes.feature.editor.canvas

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import it.tratto.notes.core.model.Stroke
import it.tratto.notes.core.model.StrokePoints
import it.tratto.notes.core.model.ToolType
import it.tratto.notes.feature.editor.tools.InkPalette
import androidx.ink.strokes.Stroke as InkStroke

/** Bridges the domain model and androidx.ink. Stable stock brushes only (docs/DESIGN.md). */
internal object InkAdapter {
    private const val EPSILON = 0.1f

    private val marker: BrushFamily by lazy { StockBrushes.marker() }
    private val pressurePen: BrushFamily by lazy { StockBrushes.pressurePen() }
    private val highlighter: BrushFamily by lazy { StockBrushes.highlighter() }

    /** Creates the brush families ahead of the first stroke. */
    fun warmUp() {
        ToolType.entries.forEach { family(it) }
    }

    fun brush(type: ToolType, colorArgb: Int, size: Float): Brush =
        Brush.createWithColorIntArgb(family(type), colorArgb, size, EPSILON)

    /** Saved ink colors never change; on "carta notte" black is only displayed as the light ink token. */
    fun displayColor(colorArgb: Int, darkPaper: Boolean, darkInkArgb: Int): Int =
        if (darkPaper && colorArgb == InkPalette.BLACK) darkInkArgb else colorArgb

    /** Builds a renderable Ink stroke from a domain stroke, in page coordinates. */
    fun toInkStroke(stroke: Stroke, displayColorArgb: Int, pressure: PressureMapping): InkStroke {
        val p = stroke.points
        val batch = MutableStrokeInputBatch()
        for (i in 0 until p.size) {
            batch.add(
                type = InputToolType.STYLUS,
                x = p.xs[i],
                y = p.ys[i],
                elapsedTimeMillis = p.timesMillis[i],
                pressure = p.pressures?.get(i)?.let(pressure::map) ?: StrokeInput.NO_PRESSURE,
                tiltRadians = p.tilts?.get(i) ?: StrokeInput.NO_TILT,
                orientationRadians = p.orientations?.get(i) ?: StrokeInput.NO_ORIENTATION,
            )
        }
        return InkStroke(brush(stroke.tool, displayColorArgb, stroke.size), batch)
    }

    /**
     * Reads the samples of a finished Ink stroke (world coordinates) into page coordinates, with the raw pressure
     * ([pressure] was applied to the wet stroke; it is undone here so the database keeps what the pen measured).
     */
    fun toPoints(inputs: StrokeInputBatch, pageTop: Float, pressure: PressureMapping): StrokePoints {
        val n = inputs.size
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        val times = LongArray(n)
        val pressures = if (inputs.hasPressure()) FloatArray(n) else null
        val tilts = if (inputs.hasTilt()) FloatArray(n) else null
        val orientations = if (inputs.hasOrientation()) FloatArray(n) else null
        val input = StrokeInput()
        val t0 = if (n > 0) inputs.populate(0, input).elapsedTimeMillis else 0L
        for (i in 0 until n) {
            inputs.populate(i, input)
            xs[i] = input.x
            ys[i] = input.y - pageTop
            times[i] = input.elapsedTimeMillis - t0
            pressures?.set(i, pressure.unmap(input.pressure))
            tilts?.set(i, input.tiltRadians)
            orientations?.set(i, input.orientationRadians)
        }
        return StrokePoints(xs, ys, times, pressures, tilts, orientations)
    }

    private fun family(type: ToolType): BrushFamily = when (type) {
        ToolType.FINELINER, ToolType.MARKER -> marker
        ToolType.BALLPOINT -> pressurePen
        ToolType.HIGHLIGHTER -> highlighter
    }
}
