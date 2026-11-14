package it.tratto.notes.core.model

/**
 * A finished ink stroke. Immutable by design (docs/SYNC.md): editing a stroke means removing it and adding new ones
 * (e.g. the partial eraser), so pages merge across devices without conflicts.
 *
 * [size] is the brush size in page units; [colorArgb] is the saved ink color (never altered by the dark theme);
 * [z] is the stacking order within the page (higher is drawn later), stable across undo, persistence and sync.
 */
data class Stroke(
    val id: StrokeId,
    val pageId: PageId,
    val tool: ToolType,
    val colorArgb: Int,
    val size: Float,
    val points: StrokePoints,
    val createdAtMillis: Long,
    val z: Double = 0.0,
) {
    /** Bounds including the brush radius: what the stroke can cover on the page. */
    val coveredBounds: Bounds by lazy { points.bounds().inflate(size / 2f) }
}

/**
 * Writing tools backed by stable androidx.ink stock brushes only (docs/DESIGN.md).
 * [drawnUnderInk] tools (highlighter) are rendered below every other stroke of the page.
 */
enum class ToolType(val drawnUnderInk: Boolean) {
    FINELINER(drawnUnderInk = false),
    BALLPOINT(drawnUnderInk = false),
    MARKER(drawnUnderInk = false),
    HIGHLIGHTER(drawnUnderInk = true),
}
