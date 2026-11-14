package it.tratto.notes.core.model

/**
 * Stylus samples of one stroke, stored as parallel primitive arrays (no per-point objects).
 * Coordinates are page units (A4 page = [Page.A4_WIDTH] x [Page.A4_HEIGHT]); [timesMillis] are relative to the
 * first sample. Pressure (0..1), tilt (0..π/2 rad) and orientation (0..2π rad) are null when the stylus does not
 * report them (they are optional on many devices).
 */
class StrokePoints(
    val xs: FloatArray,
    val ys: FloatArray,
    val timesMillis: LongArray,
    val pressures: FloatArray? = null,
    val tilts: FloatArray? = null,
    val orientations: FloatArray? = null,
) {
    init {
        val n = xs.size
        require(ys.size == n && timesMillis.size == n) { "x, y and time arrays must have the same size" }
        require(pressures == null || pressures.size == n) { "pressure array size mismatch" }
        require(tilts == null || tilts.size == n) { "tilt array size mismatch" }
        require(orientations == null || orientations.size == n) { "orientation array size mismatch" }
    }

    val size: Int get() = xs.size

    fun bounds(): Bounds {
        require(size > 0) { "an empty stroke has no bounds" }
        var minX = xs[0]; var minY = ys[0]; var maxX = xs[0]; var maxY = ys[0]
        for (i in 1 until size) {
            minX = minOf(minX, xs[i]); maxX = maxOf(maxX, xs[i])
            minY = minOf(minY, ys[i]); maxY = maxOf(maxY, ys[i])
        }
        return Bounds(minX, minY, maxX, maxY)
    }

    /** Copy of the samples in [from] until [until], with times rebased on the first kept sample. */
    fun slice(from: Int, until: Int): StrokePoints {
        val t0 = timesMillis[from]
        return StrokePoints(
            xs = xs.copyOfRange(from, until),
            ys = ys.copyOfRange(from, until),
            timesMillis = LongArray(until - from) { timesMillis[from + it] - t0 },
            pressures = pressures?.copyOfRange(from, until),
            tilts = tilts?.copyOfRange(from, until),
            orientations = orientations?.copyOfRange(from, until),
        )
    }

    override fun equals(other: Any?): Boolean = other is StrokePoints &&
        xs.contentEquals(other.xs) && ys.contentEquals(other.ys) &&
        timesMillis.contentEquals(other.timesMillis) &&
        pressures.contentEquals(other.pressures) && tilts.contentEquals(other.tilts) &&
        orientations.contentEquals(other.orientations)

    override fun hashCode(): Int {
        var result = xs.contentHashCode()
        result = 31 * result + ys.contentHashCode()
        result = 31 * result + timesMillis.contentHashCode()
        return result
    }

    override fun toString(): String = "StrokePoints(size=$size)"
}

data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    fun inflate(by: Float) = Bounds(minX - by, minY - by, maxX + by, maxY + by)

    fun intersects(other: Bounds): Boolean =
        minX <= other.maxX && other.minX <= maxX && minY <= other.maxY && other.minY <= maxY
}
